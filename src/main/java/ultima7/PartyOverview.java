package ultima7;

import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.scenes.scene2d.Touchable;
import com.badlogic.gdx.scenes.scene2d.ui.Image;
import com.badlogic.gdx.scenes.scene2d.ui.Label;
import com.badlogic.gdx.scenes.scene2d.ui.ProgressBar;
import com.badlogic.gdx.scenes.scene2d.ui.Skin;
import com.badlogic.gdx.scenes.scene2d.ui.Table;
import com.badlogic.gdx.utils.Align;
import com.badlogic.gdx.utils.Scaling;
import java.util.ArrayList;
import java.util.List;
import java.util.function.IntFunction;
import ultima7.GameData.ObjectEntry;

final class PartyOverview extends Table {

    private static final int NO_SPELL = -1;
    private static final Color HEALTH = new Color(0x90c49aff);
    private static final Color LOW = new Color(0xff867aff);
    private static final Color MANA = new Color(0x89bde8ff);
    private final UsecodeWorld world;
    private final Skin skin;
    private final IntFunction<Texture> portrait;
    private final List<Member> rows = new ArrayList<>();
    private float untilRefresh;

    PartyOverview(Skin skin, UsecodeWorld world, IntFunction<Texture> portrait) {
        this.skin = skin;
        this.world = world;
        this.portrait = portrait;
        setTouchable(Touchable.disabled);
        setName("party-overview");
    }

    @Override
    public void act(float delta) {
        super.act(delta);
        untilRefresh -= delta;
        if (untilRefresh <= 0) {
            refresh();
        }
    }

    void refresh() {
        untilRefresh = .25f;
        List<ObjectEntry> party = world.partyMembers();
        boolean rebuild = party.size() != rows.size();
        for (int i = 0; !rebuild && i < party.size(); i++) {
            rebuild = party.get(i) != rows.get(i).actor;
        }
        if (rebuild) {
            clearChildren();
            rows.clear();
            for (ObjectEntry actor : party) {
                if (rows.size() % 2 == 0 && !rows.isEmpty()) {
                    row();
                }
                Member member = new Member(skin, actor, portrait.apply(actor.npc.id), NO_SPELL);
                member.setBackground(skin.newDrawable("white", new Color(0x32302cff)));
                member.pad(12);
                rows.add(member);
                add(member).growX().uniformX().minWidth(0).space(12);
            }
            if (rows.size() % 2 == 1) {
                add().growX().uniformX();
            }
        }
        for (Member row : rows) {
            row.update(world);
        }
    }

    /**
     * Shared by the main roster and the smaller, selectable spell targets.
     */
    static final class Member extends Table {

        final ObjectEntry actor;
        private final int spell;
        private final Label condition;
        private final Meter health, mana;

        Member(Skin skin, ObjectEntry actor, Texture face, int spell) {
            this.actor = actor;
            this.spell = spell;
            setTouchable(Touchable.disabled);
            boolean compact = spell != NO_SPELL;
            condition = new Label("", skin, "section");
            condition.setName((compact ? "spell-condition-" : "party-condition-") + actor.npc.id);
            health = new Meter(skin, "HP", HEALTH);
            mana = new Meter(skin, "MP", MANA);
            Image photo = face == null ? new Image() : new Image(face);
            photo.setScaling(Scaling.fit);
            add(photo).size(compact ? 56 : 72).padRight(compact ? 8 : 12);
            Table info = new Table();
            Label name = new Label(actor.npc.id == 0 ? "Avatar" : UsecodeWorld.name(actor),
                    new Label.LabelStyle(skin.getFont(compact ? "hud18" : "medium24"), GameFrame.GOLD));
            name.setEllipsis(true);
            info.add(name).minWidth(0).growX().padBottom(4);
            info.add(condition).right().padLeft(4).padBottom(4);
            info.row();
            info.add(health).colspan(2).growX().row();
            info.add(mana).colspan(2).growX();
            add(info).growX().minWidth(0);
        }

        void update(UsecodeWorld world) {
            int[] stats = world.actorProperties(actor);
            updateCondition(world, stats[3]);
            health.update(stats[3], stats[0], stats[3] * 3 <= stats[0] ? LOW : HEALTH);
            mana.setVisible(stats[6] > 0);
            if (mana.isVisible()) {
                mana.update(stats[5], stats[6], MANA);
            }
        }

        private void updateCondition(UsecodeWorld world, int hp) {
            long flags = world.objectFlags(actor);
            boolean poisoned = (flags & (1L << StatusEffects.POISON)) != 0;
            boolean protectedByMagic = (flags & (1L << StatusEffects.PROTECTION)) != 0;
            boolean invisible = (flags & (1L << StatusEffects.INVISIBLE)) != 0;
            // The spell picker prioritizes its own effect. The roster shows ailments first.
            condition.setColor(LOW);
            if (world.isDead(actor)) {
                condition.setText("Dead");
            } else if (spell == SpellCatalog.PROTECTION && protectedByMagic) {
                condition.setText("Protected");
                condition.setColor(HEALTH);
            } else if (spell == SpellCatalog.INVISIBILITY && invisible) {
                condition.setText("Invisible");
                condition.setColor(HEALTH);
            } else if (spell == SpellCatalog.CURE && poisoned) {
                condition.setText("Poisoned");
            } else if (hp <= 0) {
                condition.setText("Unconscious");
            } else if (world.asleep(actor)) {
                condition.setText("Asleep");
            } else if (poisoned) {
                condition.setText("Poisoned");
            } else if ((flags & (1L << StatusEffects.PARALYSIS)) != 0) {
                condition.setText("Paralyzed");
            } else if ((flags & (1L << StatusEffects.CURSE)) != 0) {
                condition.setText("Cursed");
            } else if ((flags & (1L << StatusEffects.CHARM)) != 0) {
                condition.setText("Charmed");
            } else if (spell == NO_SPELL && (protectedByMagic || invisible)) {
                condition.setText(protectedByMagic ? "Protected" : "Invisible");
                condition.setColor(HEALTH);
            } else {
                condition.setText("");
            }
        }
    }

    private static final class Meter extends Table {

        final ProgressBar bar;
        final Label value;
        private int lastCurrent = Integer.MIN_VALUE, lastMaximum;

        Meter(Skin skin, String caption, Color color) {
            var style = new ProgressBar.ProgressBarStyle();
            style.background = skin.newDrawable("white", new Color(0x161614ff));
            style.knobBefore = skin.newDrawable("white");
            style.background.setMinHeight(6);
            style.knobBefore.setMinHeight(6);
            bar = new ProgressBar(0, 1, .001f, false, style);
            value = new Label("", skin, "section");
            value.setAlignment(Align.right);
            Label key = new Label(caption, skin, "section");
            key.setColor(color);
            add(key).width(24);
            add(bar).width(0).growX().pad(0, 4, 0, 8);
            add(value).size(48, 21);
        }

        void update(int current, int maximum, Color color) {
            if (current == lastCurrent && maximum == lastMaximum) {
                return;
            }
            lastCurrent = current;
            lastMaximum = maximum;
            bar.setColor(color);
            bar.setValue(current / (float) Math.max(1, maximum));
            value.setColor(color);
            value.setText(current + " / " + maximum);
        }
    }
}
