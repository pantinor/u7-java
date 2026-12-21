package ultima7;

import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.scenes.scene2d.InputEvent;
import com.badlogic.gdx.scenes.scene2d.utils.ClickListener;
import com.badlogic.gdx.scenes.scene2d.Stage;
import com.badlogic.gdx.scenes.scene2d.ui.Dialog;
import com.badlogic.gdx.scenes.scene2d.ui.CheckBox;
import com.badlogic.gdx.scenes.scene2d.ui.SelectBox;
import com.badlogic.gdx.scenes.scene2d.Actor;
import com.badlogic.gdx.scenes.scene2d.utils.ChangeListener;
import com.badlogic.gdx.scenes.scene2d.ui.Image;
import com.badlogic.gdx.scenes.scene2d.ui.Label;
import com.badlogic.gdx.scenes.scene2d.ui.ScrollPane;
import com.badlogic.gdx.scenes.scene2d.ui.Skin;
import com.badlogic.gdx.scenes.scene2d.ui.Table;
import com.badlogic.gdx.scenes.scene2d.ui.TextButton;
import com.badlogic.gdx.scenes.scene2d.ui.ProgressBar;
import com.badlogic.gdx.utils.Align;
import com.badlogic.gdx.utils.Scaling;
import java.util.List;
import java.util.StringJoiner;
import java.util.function.IntFunction;
import ultima7.GameData.ObjectEntry;

final class StatsDialog extends Dialog {

    private static final int CAPTION_WIDTH = 144, MAX_COLUMN_WIDTH = 150, COLUMN_GAP = 2;
    private static final Color GOLD = new Color(0xffd679ff);
    private static final Color HEALTH = new Color(0xa9e7acff);
    private static final Color LOW = new Color(0xff867aff);
    private static final Color MANA = new Color(0x9cd6ffff);
    private static final String[] ROWS = {"Strength", "Dexterity", "Intelligence", "Combat", "Magic",
        "Health", "Mana", "Experience", "Level", "Training Points", "Food", "Conditions"};

    StatsDialog(Skin skin, UsecodeWorld world, IntFunction<Texture> portrait, Runnable close) {
        super("", skin, "dialog");
        setName("party-stats");
        setMovable(false);
        setModal(true);
        addListener(new ClickListener(-1) {
            @Override
            public void clicked(InputEvent event, float x, float y) {
                for (Actor a = event.getTarget(); a != null && a != StatsDialog.this; a = a.getParent()) {
                    if (a instanceof SelectBox || a instanceof CheckBox || a instanceof TextButton) return;
                }
                close.run();
            }
        });
        getTitleTable().setVisible(false);
        setBackground(skin.newDrawable("white", new Color(0x262522ff)));
        pad(16, 24, 18, 24);
        rebuild(skin, world, portrait, 0);
    }

    private void rebuild(Skin skin, UsecodeWorld world, IntFunction<Texture> portrait, int eaten) {
        Table body = getContentTable();
        body.clearChildren();
        Table top = new Table();
        Label title = new Label("Party Stats", skin, "default-24");
        title.setColor(GOLD);
        List<ObjectEntry> party = world.partyMembers();
        int portions = world.partyFood().size();
        boolean hasFood = portions > 0;
        top.add(title).expandX().left();
        SelectBox<String> guard = new SelectBox<>(skin, "default-16");
        guard.setName("stats-guard");
        String[] names = new String[party.size()];
        int guarded = 0;
        for (int i = 0; i < party.size(); i++) {
            names[i] = i == 0 ? "Avatar" : UsecodeWorld.name(party.get(i));
            if (party.get(i).npc.guarded) guarded = i;
        }
        guard.setItems(names);
        guard.setSelectedIndex(guarded);
        guard.addListener(change(() -> world.guardMember(party.get(guard.getSelectedIndex()))));
        top.add(new Label("Auto aid uses a readied spellbook, mana and reagents.", skin, "default-14")).padRight(24);
        top.add(new Label("Protect mode guards", skin)).padRight(8);
        top.add(guard).width(150).height(28);
        body.add(top).growX().padBottom(12).row();

        Table grid = new Table();
        grid.top();
        grid.add().width(CAPTION_WIDTH);
        var barStyle = new ProgressBar.ProgressBarStyle();
        barStyle.background = skin.newDrawable("white", new Color(0x181714ff));
        barStyle.knobBefore = skin.newDrawable("white", GOLD);
        barStyle.background.setMinHeight(6);
        barStyle.knobBefore.setMinHeight(6);
        ProgressBar[] bars = new ProgressBar[party.size()];
        Label[][] columns = new Label[party.size()][ROWS.length];
        for (int i = 0; i < party.size(); i++) {
            ObjectEntry member = party.get(i);
            Table header = new Table();
            header.setBackground(skin.newDrawable("white", new Color(0x383631ff)));
            Texture face = portrait.apply(member.npc.id);
            Image image = face == null ? new Image() : new Image(face);
            image.setName("stats-portrait-" + i);
            image.setScaling(Scaling.fit);
            header.add(image).size(84).padTop(8).row();
            Label name = new Label(i == 0 ? "Avatar" : UsecodeWorld.name(member), skin, "section");
            name.setName("stats-name-" + i);
            name.setColor(GOLD);
            header.add(name).pad(6, 4, 8, 4).row();
            if (i > 0) {
                TextButton dismiss = new TextButton("Dismiss", skin);
                dismiss.setName("stats-dismiss-" + member.npc.id);
                dismiss.setDisabled(world.isDead(member));
                dismiss.addListener(change(() -> {
                    world.dismissCompanion(member);
                    rebuild(skin, world, portrait, 0);
                    validate();
                }));
                header.add(dismiss).width(94).height(28).padBottom(6);
            } else if (party.size() > 1) {
                header.add().height(34);
            }
            grid.add(header).minWidth(98).uniformX().growX().padLeft(COLUMN_GAP);
            for (int r = 0; r < ROWS.length; r++) {
                Label label = new Label("", skin, "section");
                label.setName("stats-" + ROWS[r] + "-" + i);
                label.setAlignment(Align.center);
                columns[i][r] = label;
            }
            int[] stats = world.actorProperties(member);
            populate(world, member, stats, columns[i]);
            int xp = stats[Progression.EXPERIENCE];
            int level = Progression.level(xp);
            int next = Progression.nextLevelXp(level);
            int base = level == 1 ? 0 : Progression.nextLevelXp(level - 1);
            boolean maxLevel = next > Progression.MAX_XP;
            ProgressBar bar = new ProgressBar(base, next, 1, false, barStyle);
            bar.setName("stats-xp-" + i);
            bar.setValue(maxLevel ? next : xp);
            bars[i] = bar;
            Label experience = columns[i][7];
            if (next >= 100000) experience.setStyle(skin.get("default-12", Label.LabelStyle.class));
            experience.setText(maxLevel ? xp + " (Max)" : xp + " / " + next);
        }
        grid.row();
        grid.add(new Label("Attack mode", skin)).left().padLeft(8);
        for (ObjectEntry member : party) {
            SelectBox<String> modes = new SelectBox<>(skin, "default-16");
            modes.setName("stats-mode-" + member.npc.id);
            modes.setItems(CombatAI.MODES);
            int mode = member.npc.attackMode;
            modes.setSelectedIndex(mode >= 0 && mode < CombatAI.MODES.length ? mode : 0);
            modes.addListener(change(() -> world.partyMode(member, modes.getSelectedIndex())));
            grid.add(modes).width(0).growX().height(28).padLeft(COLUMN_GAP).padTop(3);
        }
        grid.row();
        grid.add(new Label("Auto aid", skin)).left().padLeft(8);
        for (ObjectEntry member : party) {
            CheckBox aid = new CheckBox("", skin, "default-16");
            aid.setName("stats-aid-" + member.npc.id);
            aid.setChecked(member.npc.autoAid);
            aid.addListener(change(() -> member.npc.autoAid = aid.isChecked()));
            grid.add(aid).height(26).padLeft(COLUMN_GAP);
        }
        grid.row();
        for (int row = 0; row < ROWS.length; row++) {
            boolean group = row == 0 || row == 5 || row == 7 || row == 10;
            if (group) {
                grid.add(new Image(skin.newDrawable("white", new Color(0x896d40ff))))
                        .colspan(party.size() + 1).height(1).growX().padTop(row == 0 ? 0 : 6).row();
            }
            Label caption = new Label(ROWS[row], skin);
            caption.setColor(GOLD);
            if (row == 10) {
                Table foodInfo = new Table();
                foodInfo.add(caption).left().row();
                Label stock = new Label(portions + " left" + (eaten > 0 ? " · " + eaten + " eaten" : ""), skin, "default-14");
                stock.setName("stats-food-stock");
                foodInfo.add(stock).left();
                grid.add(foodInfo).left().padLeft(8);
            } else {
                grid.add(caption).left().padLeft(8);
            }
            var shade = skin.newDrawable("white", new Color(row % 2 == 0 ? 0x353430ff : 0x302f2bff));
            for (int i = 0; i < columns.length; i++) {
                Label value = columns[i][row];
                if (row == 10) {
                    ObjectEntry member = party.get(i);
                    boolean full = world.actorProperties(member)[9] >= 31;
                    TextButton eat = new TextButton(full ? "Full" : hasFood ? "Eat to Full" : "No food", skin);
                    eat.setName("stats-eat-" + member.npc.id);
                    eat.setDisabled(full || !hasFood || !world.canEat(member));
                    eat.addListener(change(() -> {
                        int used = world.eatToFull(member);
                        rebuild(skin, world, portrait, used);
                        validate();
                    }));
                    Table food = new Table();
                    food.setBackground(shade);
                    food.add(value).padTop(2).row();
                    food.add(eat).width(94).height(26).padBottom(3);
                    grid.add(food).grow().padLeft(COLUMN_GAP);
                    continue;
                }
                if (row == 7) {
                    Table xpCell = new Table();
                    xpCell.setBackground(shade);
                    xpCell.add(value).padBottom(4).row();
                    xpCell.add(bars[i]).width(0).growX().height(6).padLeft(8).padRight(8);
                    grid.add(xpCell).grow().padLeft(COLUMN_GAP).minHeight(44);
                    continue;
                }
                Label.LabelStyle style = new Label.LabelStyle(value.getStyle());
                style.background = shade;
                value.setStyle(style);
                grid.add(value).grow().minHeight(value.getPrefHeight() + 7).padLeft(COLUMN_GAP);
            }
            grid.row();
        }
        ScrollPane pane = new ScrollPane(grid, skin);
        pane.setName("stats-grid");
        pane.setFadeScrollBars(false);
        pane.setOverscroll(false, false);
        body.add(pane).grow().minSize(0).maxWidth(CAPTION_WIDTH + party.size() * (MAX_COLUMN_WIDTH + COLUMN_GAP));
    }

    private static ChangeListener change(Runnable update) {
        return new ChangeListener() {
            @Override public void changed(ChangeEvent event, Actor actor) {
                update.run();
            }
        };
    }

    void fit(Stage stage) {
        setBounds(0, 0, stage.getWidth(), stage.getHeight());
        validate();
    }

    private static void populate(UsecodeWorld world, ObjectEntry member, int[] p, Label[] values) {
        long flags = world.objectFlags(member);
        boolean asleep = (flags & 1L << 1) != 0, charmed = (flags & 1L << 2) != 0;
        boolean cursed = (flags & 1L << 3) != 0, paralyzed = (flags & 1L << 7) != 0;
        boolean dead = world.isDead(member);

        int[] attributes = {p[0], p[1], p[2], p[4]};
        for (int i = 0; i < attributes.length; i++) {
            int value = attributes[i];
            if ((i != 0 && dead) || ((i == 1 || i == 3) && (asleep || paralyzed || p[3] <= 0))) {
                value = i == 1 ? 0 : 1;
            } else {
                if (i != 0 && (charmed || asleep)) {
                    value--;
                }
                if ((flags & 1L << 12) != 0) {
                    value += Math.min(value, 15);
                }
                if (cursed) {
                    value -= 3;
                }
            }
            values[i].setText(Integer.toString(value));
        }
        values[4].setText(Integer.toString(p[6]));
        values[5].setText(p[3] + " / " + p[0]);
        values[5].setColor(p[3] * 3 <= p[0] ? LOW : HEALTH);
        values[6].setText(p[5] + " / " + p[6]);
        values[8].setText(Integer.toString(Progression.level(p[8])));
        values[9].setText(Integer.toString(p[7]));
        StringJoiner status = new StringJoiner("\n");
        if (dead) {
            status.add("Dead");
        } else if (p[3] <= 0) {
            status.add("Unconscious");
        }
        if (asleep) {
            status.add("Asleep");
        }
        if ((flags & 1L << 8) != 0) {
            status.add("Poisoned");
        }
        if (charmed) {
            status.add("Charmed");
        }
        if (p[9] <= 9) {
            status.add(UsecodeWorld.hunger(p[9]));
        }
        if ((flags & 1L << 9) != 0) {
            status.add("Protected");
        }
        if (cursed) {
            status.add("Cursed");
        }
        if (paralyzed) {
            status.add("Paralyzed");
        }
        if ((flags & 1L) != 0) {
            status.add("Invisible");
        }
        if ((flags & 1L << 12) != 0) {
            status.add("Might");
        }

        values[6].setColor(MANA);
        values[10].setText(p[9] + " / 31");
        if (p[9] <= 9) {
            values[10].setColor(LOW);
        }
        values[11].setText(status.length() == 0 ? "None" : status.toString());
    }
}
