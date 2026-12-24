// Run with Node from the project root. Reads the original BG data, never writes it.
import { readFileSync } from 'node:fs';
import { join } from 'node:path';
import { createHash } from 'node:crypto';
import assert from 'node:assert/strict';

const [, , data, exult, option, trace] = process.argv;
assert(data && exult && (!option || option === '--functions' || option === '--trace' && trace),
    'Usage: node tools/usecode-audit.mjs <STATIC> <exult checkout> [--functions | --trace <log>]');
const read = (...path) => readFileSync(join(...path), 'utf8');
const java = name => read('src/main/java/ultima7', name + '.java');
const source = java('Usecode');
const world = java('UsecodeWorld');
const hex = (v, width = 2) => v.toString(16).toUpperCase().padStart(width, '0');
const ids = values => [...values].sort((a,b) => a - b).map(id => hex(id, 4)).join(' ');
const dispatch = (s, start, end) => {
    const i = s.indexOf(start), j = s.indexOf(end, i);
    assert(i >= 0 && j > i, 'Inspect changed Java dispatch: ' + start);
    return s.slice(i, j);
};
const cases = (s, start, end) => new Set([...dispatch(s, start, end)
    .matchAll(/^\s*case (0x[\da-f]+):/gim)].map(m => Number(m[1])));
const vm = cases(source, 'switch (op)', 'default:');
const scheduler = java('UsecodeScheduler');
const commands = cases(scheduler, 'switch (op)', 'default:');
for (const [, lo, hi] of scheduler.matchAll(/op >= (0x[\da-f]+) && op <= (0x[\da-f]+)/gi)) {
    for (let op = Number(lo); op <= Number(hi); op++) commands.add(op);
}
const names = new Map([...read(exult, 'usecode/bgintrinsics.h')
    .matchAll(/USECODE_INTRINSIC_PTR\((\w+)\),\s*\/\/ (0x[\da-f]+)/gi)].map(m => [Number(m[2]), m[1]]));
// Only dispatch labels count as handlers. The enum also describes unused slots.
const intrinsicIds = new Map();
for (const [, label, value] of java('BgIntrinsic').matchAll(/^\s*(\w+)\((0x[\da-f]+)\)/gim)) {
    const id = Number(value);
    const name = names.get(id)?.toUpperCase();
    assert(name && (label === name || label === name + '_' + hex(id)), 'Check BG intrinsic ' + label);
    intrinsicIds.set(label, id);
}
const handlers = s => {
    const ids = new Set();
    const body = dispatch(s, 'switch (intrinsic)', 'default:');
    for (const [, label] of body.matchAll(/^\s*case (\w+):/gm)) {
        assert(intrinsicIds.has(label), 'Unknown intrinsic label ' + label);
        ids.add(intrinsicIds.get(label));
    }
    return ids;
};
const session = handlers(source);
const actions = handlers(world);
const opNames = new Map([...read(exult, 'usecode/opcodes.h')
    .matchAll(/UC_(\w+)\s*=\s*(0x[\da-f]+)/gi)].map(m => [Number(m[2]), m[1]]));
const commandNames = new Map([...read(exult, 'usecode/ucscriptop.h')
    .matchAll(/^\s*(\w+)\s*=\s*(0x[\da-f]+)(?:\s*\+\s*(\d+))?\s*[,\s]/gim)]
    .map(m => [Number(m[2]) + Number(m[3] || 0), m[1]]));
const owner = id => session.has(id) ? 'Session' : actions.has(id) ? 'World' : 'MISSING';

// Operand sizes in original 16-bit BG bytecode. Stop on an unknown instruction
// instead of treating its operands (or a string or an extern) as opcodes.
const sizes = new Map();
for (const [width, list] of [
    [0, '09 0A 0B 0C 0D 0E 0F 10 13 14 16 17 18 19 1A 22 25 2C 2D 2E 30 32 33 3E 3F 40 48 4A 4B'],
    [1, '44'], [2, '04 05 06 12 1C 1D 1E 1F 21 24 26 2F 42 43 46 47'],
    [3, '38 39'], [4, '07 31'], [10, '02']
]) for (const op of list.split(' ')) sizes.set(parseInt(op, 16), width);

// A second instruction set lives inside arrays passed to intrinsics 01 and 02.
// Only count inline, straight-line literals. Locals can expand into multiple
// array elements, so don't assume their size or scan arbitrary PUSHB operands.
const commandCounts = new Map(), callbacks = new Set();
const dynamic = new Map();
let literalSites = 0, callbackSites = 0;
function checkScript(block) {
    let index = block.length - 1;
    const target = block[index];
    if (target?.op === 0x38) { // Target expression is a CALLIS with simple inputs.
        index -= target.count;
        if (index < 0 || !block.slice(index, -1).every(t => [0x1f, 0x21, 0x3e].includes(t.op))) return;
    } else if (![0x1f, 0x21, 0x3e].includes(target?.op)) return;
    const array = block[--index];
    if (array?.op !== 0x1e || index < array.value) return;
    const items = block.slice(index - array.value, index).reverse();
    if (items.some(t => ![0x1d, 0x1f, 0x44].includes(t.op))) return;
    literalSites++;
    for (let i = 0; i < items.length;) {
        const op = items[i++].value;
        assert(commandNames.has(op), 'Review scheduled command ' + op);
        commandCounts.set(op, (commandCounts.get(op) || 0) + 1);
        const v = items[i]?.value;
        if (op === 0x55 || op === 0x80) {
            callbackSites++;
            callbacks.add(v);
        }
        if (op === 0x0c) i += 3;
        else if ([0x0b, 0x49, 0x53, 0x78, 0x80].includes(op)) i += 2;
        else if ([0x24, 0x27, 0x28, 0x29, 0x2b, 0x46, 0x52, 0x54, 0x55, 0x56, 0x58, 0x59, 0x5a].includes(op)) {
            i++;
            if (op === 0x54 && v >= 0 && v <= 255 && [0, 1].includes(items[i]?.value)) i++;
            if (op === 0x55 && v >= 0 && v < 256 && items[i]?.value === 0) i++;
        }
        assert(i <= items.length, 'Truncated command ' + hex(op));
    }
}

const buf = readFileSync(join(data, 'USECODE'));
const functions = new Map(), ops = new Map(), intrinsics = new Map();
const reads = new Set(), writes = new Set();
let textBytes = 0, codeBytes = 0, instructions = 0, branches = 0, calls = 0, sites = 0;
for (let p = 0; p < buf.length;) {
    const id = buf.readUInt16LE(p), end = p + 4 + buf.readUInt16LE(p + 2);
    assert(id < 0xfffe && end <= buf.length && !functions.has(id), 'Invalid BG record at ' + p);
    const textSize = buf.readUInt16LE(p + 4), header = p + 6 + textSize;
    const locals = buf.readUInt16LE(header) + buf.readUInt16LE(header + 2);
    const n = buf.readUInt16LE(header + 4);
    const base = header + 6 + n * 2;
    assert(base <= end);
    const code = buf.subarray(base, end);
    const externs = Array.from({length: n}, (_, i) => buf.readUInt16LE(header + 6 + i * 2));
    const targets = [], offsets = new Set(), callees = new Set(), used = new Set(), decoded = [];
    const f = {offset: p, textSize, codeSize: code.length, callees, used, reads: new Set(), writes: new Set(), unscanned: 0};
    functions.set(id, f);
    textBytes += textSize;
    codeBytes += code.length;
    for (let pc = 0; pc < code.length;) {
        offsets.add(pc);
        const op = code[pc], width = sizes.get(op), next = pc + width + 1;
        const location = hex(id, 4) + '+' + hex(pc, 4);
        assert(next <= code.length, 'Unknown/truncated opcode ' + hex(op) + ' at ' + location);
        instructions++;
        ops.set(op, (ops.get(op) || 0) + 1);
        const a = width >= 2 ? code.readUInt16LE(pc + 1) : undefined;
        const value = op === 0x44 ? code[pc + 1] : op === 0x1f ? code.readInt16LE(pc + 1) : a;
        decoded.push({pc, op, value, count: width === 3 ? code[pc + 3] : 0});
        if ([2, 4, 5, 6, 7, 0x31].includes(op)) targets.push(next + code.readInt16LE(next - 2));
        if ([0x1c, 0x1d].includes(op)) assert(a < textSize, 'Bad string at ' + location);
        if ([2, 0x12, 0x21, 0x26, 0x2f, 0x46].includes(op)) {
            for (let i = 0; i < (op === 2 ? 4 : 1); i++)
                assert(code.readUInt16LE(pc + 1 + 2*i) < locals, 'Bad local at ' + location);
        }
        if (op === 0x42) {
            reads.add(a);
            f.reads.add(a);
        }
        if (op === 0x43) {
            writes.add(a);
            f.writes.add(a);
        }
        if (op === 0x24 || op === 0x47) {
            const callee = op === 0x24 ? externs[a] : a;
            assert(callee !== undefined, 'Bad extern at ' + location);
            callees.add(callee);
            calls++;
        }
        if (op === 0x38 || op === 0x39) {
            if (!intrinsics.has(a)) intrinsics.set(a, {sites: [], callers: new Set(), arities: new Set()});
            const use = intrinsics.get(a);
            use.sites.push(location);
            use.callers.add(id);
            use.arities.add(code[pc + 3]);
            used.add(a);
            sites++;
        }
        pc = next;
    }
    for (const target of targets) assert(offsets.has(target), 'Bad branch in ' + hex(id, 4));
    const leaders = new Set(targets), block = [];
    for (const ins of decoded) {
        if (leaders.has(ins.pc)) block.length = 0;
        if ([0x38, 0x39].includes(ins.op) && [1, 2].includes(ins.value)) {
            const before = literalSites;
            checkScript(block);
            if (literalSites === before) {
                f.unscanned++;
                dynamic.set(hex(id, 4) + '+' + hex(ins.pc, 4), {
                    calls: 0, scheduled: 0, commands: new Set(), errors: 0, probes: new Set()
                });
            }
        }
        block.push(ins);
    }
    branches += targets.length;
    p = end;
}

const unresolved = new Set(), allFlags = new Set([...reads, ...writes]);
for (const f of functions.values()) {
    for (const dest of f.callees) if (!functions.has(dest)) unresolved.add(dest);
}
// Conservative reverse closure, including conditional, dead and recursive paths.
function closure(direct) {
    const affected = new Set(direct);
    for (let before = -1; before !== affected.size;) {
        before = affected.size;
        for (const [id, f] of functions) if ([...f.callees].some(i => affected.has(i))) affected.add(id);
    }
    return affected;
}
const sorted = map => [...map.keys()].sort((a,b) => a - b);
const byOwner = type => sorted(intrinsics).filter(i => owner(i) === type);
const total = type => byOwner(type).reduce((n,i) => n + intrinsics.get(i).sites.length, 0);
const missing = byOwner('MISSING');
const direct = new Set(missing.flatMap(i => [...intrinsics.get(i).callers]));
const viaCalls = new Map(missing.map(i => [i, closure(intrinsics.get(i).callers)]));
const out = console.log;
if (option === '--trace') {
    let probe = '';
    for (const line of read(trace).split(/\r?\n/)) {
        const marker = line.match(/UC scenario=([\w-]*)/);
        if (marker) {
            probe = marker[1];
            continue;
        }
        const hit = line.match(/UC ([0-9A-F]{4}\+[0-9A-F]{4}) .*?(intrinsic|command)=([0-9A-F]+) outcome=(\S+)/);
        if (!hit || !dynamic.has(hit[1])) continue;
        const site = dynamic.get(hit[1]);
        if (hit[2] === 'intrinsic') {
            site.calls++;
            if (probe) site.probes.add(probe);
            if (hit[4] === '1') site.scheduled++;
        } else site.commands.add(hit[3]);
        if (hit[4].toLowerCase() === 'error') site.errors++;
    }
    out('function+offset,calls,scheduled,commands,errors,probes');
    for (const [site, s] of dynamic)
        out([site, s.calls, s.scheduled, [...s.commands].sort().join(' '), s.errors,
            [...s.probes].sort().join(' ')].join(','));
    const rows = [...dynamic.values()];
    console.error('%d of %d dynamic scheduling sites reached, %d ran commands, %d rejected all calls, %d had errors',
        rows.filter(s => s.calls).length, rows.length, rows.filter(s => s.commands.size).length,
        rows.filter(s => s.calls && !s.scheduled).length, rows.filter(s => s.errors).length);
} else if (option === '--functions') {
    const list = (values, width = 2) => sorted(values).map(i => '0x' + hex(i, width)).join(' ');
    out('function,record_offset_bytes,text_bytes,code_bytes,callees,intrinsics,missing_direct,missing_including_callees,flags_read,flags_written,unscanned_schedules');
    for (const id of sorted(functions)) {
        const f = functions.get(id);
        out(['0x' + hex(id, 4), f.offset, f.textSize, f.codeSize, list(f.callees, 4), list(f.used),
            list(new Set(missing.filter(i => f.used.has(i)))), list(new Set(missing.filter(i => viaCalls.get(i).has(id)))),
            list(f.reads, 4), list(f.writes, 4), f.unscanned].join(','));
    }
} else {
    printInventory();
}

function printInventory() {
    out('# Black Gate usecode inventory\n');
    out('Generated by [usecode-audit.mjs](../tools/usecode-audit.mjs). See the [audit](usecode-audit.md) for interpretation.\n');
    out('USECODE SHA-256 `' + createHash('sha256').update(buf).digest('hex') + '`\n');
    out('- %d bytes, %d functions, %d string bytes, %d code bytes', buf.length, functions.size, textBytes, codeBytes);
    out('- %d instructions, %d distinct opcodes, %d branches, %d CALL/CALLE sites, unresolved targets %s', instructions, ops.size, branches, calls, ids(unresolved) || 'none');
    out('- %d distinct flags, %d read, %d written, highest index %d', allFlags.size, reads.size, writes.size, Math.max(...allFlags));
    out('- %d intrinsic IDs, %d call sites', intrinsics.size, sites);
    for (const type of ['Session','World','MISSING']) out('- %s — %d IDs and %d sites', type, byOwner(type).length, total(type));
    out('- %d functions directly reference a missing ID, %d including transitive CALL/CALLE callers', direct.size, closure(direct).size);
    if (missing.length) {
        out('\n## Missing ordinary dispatch\n');
        out('Offsets are hexadecimal from the first instruction, before execution. Each entry is function+offset.\n');
        out('| ID | Name | Functions including callers | Direct sites |\n|---|---|---:|---|');
        for (const id of missing) {
            const use = intrinsics.get(id);
            out('| %s | %s | %d | %s |', hex(id), names.get(id), viaCalls.get(id).size, use.sites.join(', '));
        }
        out('\nCaller counts include conditional paths, exclude scheduled callbacks and can overlap.\n');
    }
    out('\n## Intrinsics\n');
    out('IDs and function numbers are hex. Counts and argument counts are decimal. A switch case only establishes dispatch. The last column shows all direct callers for small sets and the first five otherwise.\n');
    out('| ID | Exult BG name | Java case | Sites | Functions | Args | Caller IDs |\n|---|---|---|---:|---:|---|---|');
    for (const id of sorted(intrinsics)) {
        const {sites, callers, arities} = intrinsics.get(id);
        const examples = ids(sorted(callers).slice(0, 5)) + (callers.size > 5 ? ' …' : '');
        out('| %s | %s | %s | %d | %d | %s | %s |', hex(id), names.get(id) ?? '?', owner(id), sites.length, callers.size, sorted(arities).join(', '), examples);
    }
    out('\n## VM instructions\n');
    out('| Opcode | Exult name | Java case | Sites |\n|---|---|---|---:|');
    for (const op of sorted(ops)) out('| %s | %s | %s | %d |', hex(op), opNames.get(op), vm.has(op) ? 'yes' : 'MISSING', ops.get(op));
    out('\n## Scheduled commands in literal arrays\n');
    const schedules = [1, 2].reduce((n, i) => n + (intrinsics.get(i)?.sites.length || 0), 0);
    out('Decoded %d of %d scheduling sites. The other %d need further analysis or runtime traces.\n', literalSites, schedules, schedules - literalSites);
    out('Found %d callback instructions and %d distinct target functions. Unresolved targets — %s.\n',
        callbackSites, callbacks.size, ids([...callbacks].filter(id => !functions.has(id))) || 'none');
    out('| Command | Exult name | Java case | Sites |\n|---|---|---|---:|');
    for (const op of sorted(commandCounts))
        out('| %s | %s | %s | %d |', hex(op), commandNames.get(op), commands.has(op) ? 'yes' : 'MISSING', commandCounts.get(op));
}
