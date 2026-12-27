package ultima7;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import javax.sound.midi.*;

class GameMusic {

    private static final int MENU = 3;
    private Path directory;
    private final ExecutorService audio = Executors.newSingleThreadExecutor(r -> new Thread(r, "Ultima MIDI"));
    private volatile Sequencer player;
    private Synthesizer synth;
    private volatile int current = -1;
    private boolean paused, unavailable;
    private volatile float volume = .20f;
    private float effectsVolume = .80f;

    GameMusic(Path directory) {
        this.directory = directory;
    }

    void setDirectory(Path directory) {
        audio.execute(() -> this.directory = directory);
    }

    void menu() {
        audio.execute(() -> start("INTRORDM.DAT", MENU, true));
    }

    void ending(int track) {
        audio.execute(() -> start("ENDSCORE.XMI", track, false));
    }

    void credits() {
        audio.execute(() -> start("INTRORDM.DAT", 4, false));
    }

    void play(int track, boolean loop) {
        if (track == 255) {
            stop();
        } else if (track > 0) {
            audio.execute(() -> start("MT32MUS.DAT", track, loop));
        }
    }

    int track() {
        return current;
    }

    boolean isPlaying() {
        Sequencer active = player;
        return volume > 0 && active != null && active.isRunning();
    }

    private void start(String archive, int track, boolean loop) {
        if (unavailable) {
            return;
        }
        try {
            Sequence sequence = read(Files.readAllBytes(directory.resolve(archive)), track);
            if (sequence == null) {
                return;
            }
            if (sequence.getTickLength() == 0) {
                current = -1;
                if (player != null) {
                    player.stop();
                }
                return;
            }
            if (player == null) {
                synth = synthesizer();
                synth.open();
                player = MidiSystem.getSequencer(false);
                player.open();
                player.getTransmitter().setReceiver(synth.getReceiver());
            }
            player.stop();
            player.setSequence(sequence);
            player.setTickPosition(0);
            player.setLoopStartPoint(0);
            player.setLoopEndPoint(-1);
            player.setLoopCount(loop ? Sequencer.LOOP_CONTINUOUSLY : 0);
            current = track;
            applyVolume();
            if (!paused) {
                player.start();
            }
        } catch (IOException | InvalidMidiDataException e) {
            System.err.println("Cannot read " + archive + " track " + track + ": " + e.getMessage());
        } catch (MidiUnavailableException | RuntimeException e) {
            unavailable = true;
            closeDevices();
            System.err.println("MIDI playback unavailable: " + e.getMessage());
        }
    }

    Synthesizer synthesizer() throws MidiUnavailableException {
        return MidiSystem.getSynthesizer();
    }

    void stop() {
        audio.execute(() -> {
            current = -1;
            if (player != null) {
                player.stop();
            }
        });
    }

    void endLoop(int track) {
        audio.execute(() -> {
            if (current == track && player != null) {
                player.setLoopCount(0);
            }
        });
    }

    void pause() {
        audio.execute(() -> {
            paused = true;
            if (player != null) {
                player.stop();
            }
        });
    }

    void resume() {
        audio.execute(() -> {
            if (paused && current >= 0 && player.getTickPosition() < player.getTickLength()) {
                player.start();
            }
            paused = false;
        });
    }

    float volume() {
        return volume;
    }

    float effectsVolume() {
        return effectsVolume;
    }

    void setEffectsVolume(float value) {
        effectsVolume = Math.max(0, Math.min(1, value));
    }

    void setVolume(float value) {
        volume = Math.max(0, Math.min(1, value));
        audio.execute(this::applyVolume);
    }

    private void applyVolume() {
        if (synth == null) {
            return;
        }
        // Universal real-time master volume leaves the score's channel dynamics intact.
        int level = Math.round(volume * 16383);
        byte[] bytes = {(byte) 0xf0, 0x7f, 0x7f, 4, 1, (byte) (level & 127), (byte) (level >> 7), (byte) 0xf7};
        try (Receiver receiver = synth.getReceiver()) {
            receiver.send(new SysexMessage(bytes, bytes.length), -1);
        } catch (InvalidMidiDataException | MidiUnavailableException e) {
            System.err.println("Cannot adjust MIDI volume: " + e.getMessage());
        }
    }

    void dispose() {
        audio.execute(this::closeDevices);
        audio.shutdown();
    }

    private void closeDevices() {
        current = -1;
        if (player != null) {
            player.close();
        }
        if (synth != null) {
            synth.close();
        }
        player = null;
        synth = null;
    }

    // Approximate MT-32 presets by instrument family. Channel 10 is percussion.
    private static final int[] GM = {
        0, 1, 2, 4, 4, 5, 5, 3, 16, 17, 18, 16, 19, 19, 19, 21,
        6, 6, 6, 7, 7, 7, 8, 8, 62, 63, 62, 63, 38, 39, 38, 39,
        88, 89, 52, 92, 97, 99, 14, 54, 98, 96, 68, 95, 81, 87, 112, 80,
        48, 49, 44, 45, 40, 41, 42, 42, 43, 46, 46, 24, 25, 26, 27, 104,
        32, 32, 33, 34, 36, 37, 35, 35, 73, 73, 72, 72, 74, 75, 64, 65,
        66, 67, 71, 71, 68, 69, 70, 22, 56, 56, 57, 57, 60, 60, 58, 61,
        61, 11, 11, 99, 112, 9, 14, 13, 12, 107, 111, 77, 78, 78, 76, 76,
        47, 117, 116, 118, 118, 116, 115, 119, 115, 112, 55, 124, 123, 94, 98, 121
    };

    static Sequence read(byte[] archive, int track) throws IOException, InvalidMidiDataException {
        ByteBuffer data = ByteBuffer.wrap(archive).order(ByteOrder.LITTLE_ENDIAN);
        if (archive.length >= 12 && data.getInt(0) == 0x4d524f46) {
            return readXmi(data.order(ByteOrder.BIG_ENDIAN), track);
        }
        if (archive.length < 128 || track < 0 || track >= data.getInt(84)
                || track >= (archive.length - 128) / 8) {
            return null;
        }
        int offset = data.getInt(128 + track * 8);
        int length = data.getInt(132 + track * 8);
        if (offset <= 0 || length <= 0 || offset > archive.length - length) {
            return null;
        }
        return instruments(MidiSystem.getSequence(new ByteArrayInputStream(archive, offset, length)));
    }

    // Miles XMIDI stores additive delays at 120 Hz and a duration after each note-on.
    private static Sequence readXmi(ByteBuffer data, int index) throws InvalidMidiDataException, IOException {
        while (data.remaining() >= 8) {
            int type = data.getInt(), size = data.getInt();
            if (size < 0 || size > data.remaining()) {
                throw new IOException("Invalid XMI chunk");
            }
            if (type == 0x464f524d || type == 0x43415420) { // FORM or CAT
                data.getInt();
            } else if (type == 0x45564e54 && index-- == 0) { // EVNT
                data.limit(data.position() + size);
                Sequence sequence = new Sequence(Sequence.SMPTE_30, 4);
                Track part = sequence.createTrack();
                long tick = 0;
                while (data.hasRemaining()) {
                    int status = data.get() & 255;
                    if (status < 128) {
                        tick += status;
                    } else if (status >= 0xf0) {
                        if (status == 0xff && (data.get() & 255) == 0x2f) {
                            break;
                        }
                        int length = variable(data);
                        data.position(data.position() + length);
                    } else {
                        int command = status & 0xf0, a = data.get() & 255;
                        int b = command == 0xc0 || command == 0xd0 ? 0 : data.get() & 255;
                        part.add(new MidiEvent(new ShortMessage(status, a, b), tick));
                        if (command == 0x90) {
                            int duration = variable(data);
                            part.add(new MidiEvent(new ShortMessage(status - 16, a, 0), tick + duration));
                        }
                    }
                }
                return instruments(sequence);
            } else {
                data.position(data.position() + size + (size & 1));
            }
        }
        return null;
    }

    private static int variable(ByteBuffer data) throws IOException {
        int value = 0;
        for (int i = 0; i < 4 && data.hasRemaining(); i++) {
            int b = data.get() & 255;
            value = (value << 7) | (b & 127);
            if (b < 128) {
                return value;
            }
        }
        throw new IOException("Invalid XMI length");
    }

    private static Sequence instruments(Sequence sequence) throws InvalidMidiDataException {
        for (Track part : sequence.getTracks()) {
            for (int i = 0; i < part.size(); i++) {
                MidiMessage message = part.get(i).getMessage();
                if (message instanceof ShortMessage) {
                    ShortMessage event = (ShortMessage) message;
                    if (event.getCommand() == ShortMessage.PROGRAM_CHANGE && event.getChannel() != 9) {
                        event.setMessage(event.getCommand(), event.getChannel(), GM[event.getData1()], 0);
                    }
                }
            }
        }
        return sequence;
    }
}
