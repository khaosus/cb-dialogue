package com.createbuilders.cbdialogue.client;

import com.createbuilders.cbdialogue.api.DialogueView;
import com.createbuilders.cbdialogue.api.DialogueView.Beat;
import com.createbuilders.cbdialogue.api.DialogueView.Choice;
import com.createbuilders.cbdialogue.api.DialogueView.Speaker;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.NarratorStatus;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.locale.Language;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;

/**
 * The dialogue box. Designed for NPCs with a lot to say and a lot of answers:
 * <ul>
 *   <li>text comes in pages of a few lines (breaking at sentence ends), never cut off; a counter shows how much is left</li>
 *   <li>answers: quest answers first, exits last, scrolling when there are many; 4+ topics fold into "Ask about..."</li>
 *   <li>H (or scrolling up over the text) shows everything said so far in this conversation</li>
 *   <li>the game keeps running; the box moves right of the chat when there is room; T opens chat and comes back</li>
 * </ul>
 */
public final class DialogueScreen extends Screen {
    // ---------------------------------------------------------------- look
    private static final int PAD = 8, LINE_H = 10, GAP = 6, PORTRAIT_W = 50, BOTTOM_MARGIN = 30, ROW_PAD = 5, SCROLLBAR_W = 3;
    private static final int BG = 0xE6101318, BORDER = 0xFF2E3440, DEFAULT_ACCENT = 0xFFD9C27A;
    private static final int TEXT = 0xFFEDEDED, NARRATION = 0xFFA8B0BC, NOTE = 0xFF9AA3AD, HINT = 0xFF6F7682;
    private static final int ROW_HOVER = 0x26FFFFFF, ROW_SELECTED = 0x38FFFFFF;
    private static final int QUEST_BAR = 0xFFE6A23C, QUEST_TEXT = 0xFFFFD866, TOPIC_BAR = 0xFF3FA7C0, TOPIC_TEXT = 0xFF8FDDEB;
    private static final int EXIT_BAR = 0xFF5E6573, EXIT_TEXT = 0xFFB8BEC8, NORMAL_BAR = 0xFF8A93A3, NORMAL_TEXT = 0xFFEDEDED;
    private static final int DISABLED_TEXT = 0xFF6B717B, BADGE = 0xFFE9C46A, CHOICE_ECHO = 0xFF9CC4E4;

    private enum Phase { BEATS, CHOICES, END }

    private enum RowType { CHOICE, GROUP, BACK }

    /** A page: some lines of one beat. */
    private record Page(Beat beat, List<FormattedText> lines, int chars, int indexInBeat, int pagesInBeat) {}

    /** An answer row as displayed (index = the server's choice index, -1 for group/back rows). */
    private record Row(RowType type, int index, @Nullable Choice choice, List<FormattedCharSequence> lines, boolean clipped,
                       Component full, int height) {}

    // ---------------------------------------------------------------- state
    private DialogueView view;
    private final List<Page> pages = new ArrayList<>();
    private int page;
    private long pageStart;
    private boolean revealAll;
    private Phase phase = Phase.BEATS;
    private boolean inTopics, historyOpen;
    private final List<Row> rows = new ArrayList<>();
    private int selected = -1, hovered = -1;
    /** The answer list scrolls a whole row at a time: the first row shown. Only whole rows are ever drawn. */
    private int firstRow;
    private double historyScroll;
    private long openedAt;
    private boolean animateIn;
    private int lastMouseX = -1, lastMouseY = -1;
    private boolean keyboardNav;
    /** When the answers appeared: picks in the first moment are ignored, so a double-click on the text can't answer unread. */
    private long choicesAt;
    private static final long ARM_MS = 350;

    // ---------------------------------------------------------------- layout
    private int px, py, pw, ph, textX, textY, textW, textH, maxLines, rowsTop, rowsH, rowsTotal, footerY;
    private boolean portrait;
    private boolean laidOut;

    public DialogueScreen() {
        super(Component.translatable("cbdialogue.screen"));
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    /** New view (or the next step of the same conversation). */
    void load(DialogueView v, boolean continued) {
        view = v;
        phase = Phase.BEATS;   // every step starts by reading (the answers come after the last page)
        page = 0;
        revealAll = false;
        inTopics = false;
        historyOpen = false;
        selected = -1;
        firstRow = 0;
        keyboardNav = false;
        pageStart = System.currentTimeMillis();
        if (!continued) {
            openedAt = pageStart;
            animateIn = ClientConfig.ANIMATIONS.get();
        }
        if (laidOut) relayout();
        // Nothing to say: straight to the answers.
        if (laidOut && pages.isEmpty()) toChoices(false);
        narrateCurrent();
    }

    @Override
    protected void init() {
        relayout();
        if (pages.isEmpty() && phase == Phase.BEATS) toChoices(false);
        laidOut = true;
    }

    private void relayout() {
        if (view == null) return;
        Minecraft mc = Minecraft.getInstance();
        // width and horizontal position
        pw = Math.min(ClientConfig.MAX_WIDTH.get(), width - 16);
        pw = Math.max(Math.min(width - 8, 220), pw);
        px = (width - pw) / 2;
        ClientConfig.Position pos = ClientConfig.POSITION.get();
        if (pos == ClientConfig.Position.AUTO) {
            var chat = mc.gui.getChat();
            int chatRight = Mth.ceil(chat.getWidth() * chat.getScale()) + 10;
            if (px < chatRight) {
                int avail = width - 8 - chatRight;
                if (avail >= 260) {
                    pw = Math.min(pw, avail);
                    px = chatRight + (avail - pw) / 2;
                }
            }
        }
        Entity e = speakerEntity();
        portrait = ClientConfig.PORTRAIT.get() && e instanceof LivingEntity;
        textX = px + PAD + (portrait ? PORTRAIT_W + 6 : 0);
        textW = pw - 2 * PAD - (portrait ? PORTRAIT_W + 6 : 0);
        maxLines = Mth.clamp((int) (height * 0.22 / LINE_H), 3, 7);

        // pages
        int keepPage = page;
        pages.clear();
        for (Beat b : view.beats()) {
            List<FormattedText> lines = font.getSplitter().splitLines(styled(b), textW, Style.EMPTY);
            List<List<FormattedText>> chunks = paginate(lines);
            for (int i = 0; i < chunks.size(); i++) {
                int chars = 0;
                for (FormattedText l : chunks.get(i)) chars += TextUtil.length(l);
                pages.add(new Page(b, chunks.get(i), chars, i, chunks.size()));
            }
        }
        page = Math.min(keepPage, Math.max(0, pages.size() - 1));
        int linesShown = 1;
        for (Page p : pages) linesShown = Math.max(linesShown, p.lines().size());
        textH = Math.max(linesShown * LINE_H, portrait ? 44 : LINE_H);

        buildRows();
        layoutVertical();
    }

    private void layoutVertical() {
        int footer = ClientConfig.HINTS.get() ? 11 : 0;
        if (phase == Phase.CHOICES && !pages.isEmpty()) {   // the answers get the room the longer pages needed
            int last = pages.get(pages.size() - 1).lines().size();
            textH = Math.max(last * LINE_H, portrait ? 44 : LINE_H);
        }
        int maxRowsH = Math.max(40, (int) (height * 0.36));
        rowsH = phase == Phase.CHOICES ? snapRows(Math.min(rowsTotal, maxRowsH)) : 0;
        ph = PAD + textH + (rowsH > 0 ? GAP + rowsH : 0) + (footer > 0 ? 4 + footer : 0) + PAD;
        ClientConfig.Position pos = ClientConfig.POSITION.get();
        py = pos == ClientConfig.Position.TOP ? 24 : height - BOTTOM_MARGIN - ph;
        if (py < 16) {   // tiny window: give the answers less room
            int over = 16 - py;
            rowsH = snapRows(Math.max(LINE_H + 2 * ROW_PAD, rowsH - over));
            ph = PAD + textH + (rowsH > 0 ? GAP + rowsH : 0) + (footer > 0 ? 4 + footer : 0) + PAD;
            py = Math.max(16, height - BOTTOM_MARGIN - ph);
        }
        textY = py + PAD;
        rowsTop = textY + textH + GAP;
        footerY = py + ph - PAD - footer + 2;
        firstRow = Mth.clamp(firstRow, 0, maxFirstRow());
    }

    /** The tallest height up to {@code max} that shows only whole rows (at least one). */
    private int snapRows(int max) {
        if (rowsTotal <= max) return rowsTotal;
        int h = 0;
        for (Row r : rows) {
            if (h + r.height() + 1 > max) break;
            h += r.height() + 1;
        }
        return Math.max(h, rows.isEmpty() ? 0 : rows.get(0).height() + 1);
    }

    private List<List<FormattedText>> paginate(List<FormattedText> lines) {
        List<List<FormattedText>> out = new ArrayList<>();
        int s = 0, n = lines.size();
        if (n == 0) {
            out.add(List.of(FormattedText.EMPTY));
            return out;
        }
        while (s < n) {
            int end = Math.min(s + maxLines, n);
            if (end < n) {   // prefer to stop at the end of a sentence, if one is near
                for (int k = end; k >= s + Math.max(1, maxLines - 2); k--) {
                    if (TextUtil.endsSentence(lines.get(k - 1))) {
                        end = k;
                        break;
                    }
                }
            }
            out.add(new ArrayList<>(lines.subList(s, end)));
            s = end;
        }
        return out;
    }

    private static FormattedText styled(Beat b) {
        MutableComponent c = b.text().copy();
        return switch (b.kind()) {
            case NARRATION -> Component.empty().append(c).withStyle(st -> st.withItalic(true).withColor(NARRATION & 0xFFFFFF));
            case NOTE -> Component.empty().append(c).withStyle(st -> st.withColor(NOTE & 0xFFFFFF));
            case SPEECH -> c;
        };
    }

    // ---------------------------------------------------------------- answers

    private void buildRows() {
        rows.clear();
        rowsTotal = 0;
        if (view == null) return;
        List<Integer> quest = new ArrayList<>(), normal = new ArrayList<>(), topics = new ArrayList<>(), exits = new ArrayList<>();
        for (int i = 0; i < view.choices().size(); i++) {
            switch (view.choices().get(i).kind()) {
                case QUEST -> quest.add(i);
                case TOPIC -> topics.add(i);
                case EXIT -> exits.add(i);
                default -> normal.add(i);
            }
        }
        boolean group = ClientConfig.GROUP_TOPICS.get() && topics.size() >= 4;
        if (inTopics && group) {
            for (int i : topics) addChoiceRow(i);
            addRow(RowType.BACK, -1, null, Component.literal("Back"));
        } else {
            inTopics = false;
            for (int i : quest) addChoiceRow(i);
            for (int i : normal) addChoiceRow(i);
            if (group) addRow(RowType.GROUP, -1, null, Component.literal("Ask about... (" + topics.size() + ")"));
            else for (int i : topics) addChoiceRow(i);
            for (int i : exits) addChoiceRow(i);
        }
        if (selected >= rows.size()) selected = rows.size() - 1;
    }

    private void addChoiceRow(int i) {
        Choice c = view.choices().get(i);
        Component label = c.kind() == Choice.Kind.TOPIC && !inTopics ? Component.literal("Ask about: ").append(c.label()) : c.label();
        addRow(RowType.CHOICE, i, c, label);
    }

    private void addRow(RowType type, int index, @Nullable Choice c, Component label) {
        int badgeW = c != null && c.badge() != null ? font.width(c.badge()) + 8 : 0;
        int labelW = Math.max(40, rowLabelW() - badgeW);
        List<FormattedCharSequence> lines = font.split(label, labelW);
        boolean clipped = lines.size() > 2;
        if (clipped) {
            List<FormattedCharSequence> two = new ArrayList<>(lines.subList(0, 1));
            List<FormattedText> second = font.getSplitter().splitLines(label, labelW * 2 - font.width("...") - 4, Style.EMPTY);
            FormattedText rest = second.size() > 1 ? FormattedText.composite(second.get(1), FormattedText.of("...")) : FormattedText.of("...");
            two.add(Language.getInstance().getVisualOrder(font.substrByWidth(rest, labelW)));
            lines = two;
        }
        int h = lines.size() * LINE_H + 2 * ROW_PAD - 1;
        rows.add(new Row(type, index, c, lines, clipped, label, h));
        rowsTotal += h + 1;
    }

    private int rowLabelW() {
        return pw - 2 * PAD - 22 - SCROLLBAR_W - 4;
    }

    private void toChoices(boolean sound) {
        if (view == null) return;
        if (view.choices().isEmpty()) {
            phase = Phase.END;
            layoutVertical();
            return;
        }
        phase = Phase.CHOICES;
        choicesAt = System.currentTimeMillis();
        page = Math.max(0, pages.size() - 1);
        revealAll = true;
        buildRows();
        layoutVertical();
        if (sound) click(1.6f, 0.2f);
        narrateChoices();
    }

    // ---------------------------------------------------------------- input

    private void advance() {
        if (phase != Phase.BEATS) return;
        if (!pageRevealed()) {
            revealAll = true;
            return;
        }
        if (page + 1 < pages.size()) {
            page++;
            revealAll = false;
            pageStart = System.currentTimeMillis();
            click(1.8f, 0.15f);
            narrateCurrent();
        } else {
            toChoices(true);
        }
    }

    private void skipAll() {
        if (phase == Phase.BEATS) toChoices(true);
    }

    private void activate(int r) {
        if (r < 0 || r >= rows.size() || DialogueClient.waiting || System.currentTimeMillis() - choicesAt < ARM_MS) return;
        Row row = rows.get(r);
        switch (row.type()) {
            case GROUP -> {
                inTopics = true;
                selected = keyboardNav ? 0 : -1;
                firstRow = 0;
                buildRows();
                layoutVertical();
                click(1.4f, 0.25f);
            }
            case BACK -> back();
            case CHOICE -> {
                Choice c = row.choice();
                if (c == null) return;
                if (!c.enabled()) {
                    if (c.hint() != null) DialogueClient.notice(DialogueClient.session, c.hint());
                    click(0.6f, 0.2f);
                    return;
                }
                click(1.0f, 0.35f);
                DialogueClient.choose(row.index(), c.label());
            }
        }
    }

    private void back() {
        if (!inTopics) return;
        inTopics = false;
        selected = -1;
        firstRow = 0;
        buildRows();
        layoutVertical();
        click(1.2f, 0.2f);
    }

    @Override
    public boolean keyPressed(int key, int scan, int mods) {
        Minecraft mc = Minecraft.getInstance();
        if (key == GLFW.GLFW_KEY_ESCAPE) {
            onClose();
            return true;
        }
        if (mc.options.keyChat.matches(key, scan)) {
            DialogueClient.openChat("");
            return true;
        }
        if (mc.options.keyCommand.matches(key, scan)) {
            DialogueClient.openChat("/");
            return true;
        }
        if (key == GLFW.GLFW_KEY_H || key == GLFW.GLFW_KEY_PAGE_UP) {
            toggleHistory();
            return true;
        }
        if (historyOpen) {
            if (key == GLFW.GLFW_KEY_UP) historyScroll += LINE_H;
            else if (key == GLFW.GLFW_KEY_DOWN) historyScroll -= LINE_H;
            else if (key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_SPACE || key == GLFW.GLFW_KEY_PAGE_DOWN) historyOpen = false;
            return true;
        }
        switch (phase) {
            case BEATS -> {
                if (key == GLFW.GLFW_KEY_SPACE || key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER || key == GLFW.GLFW_KEY_RIGHT) advance();
                else if (key == GLFW.GLFW_KEY_TAB || (key >= GLFW.GLFW_KEY_1 && key <= GLFW.GLFW_KEY_9)) skipAll();
                return true;
            }
            case END -> {
                if (key == GLFW.GLFW_KEY_SPACE || key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER) onClose();
                return true;
            }
            case CHOICES -> {
                if (key >= GLFW.GLFW_KEY_1 && key <= GLFW.GLFW_KEY_9) {
                    activate(key - GLFW.GLFW_KEY_1);
                    return true;
                }
                if (key >= GLFW.GLFW_KEY_KP_1 && key <= GLFW.GLFW_KEY_KP_9) {
                    activate(key - GLFW.GLFW_KEY_KP_1);
                    return true;
                }
                if (key == GLFW.GLFW_KEY_DOWN || key == GLFW.GLFW_KEY_UP) {
                    keyboardNav = true;
                    int n = rows.size();
                    if (n > 0) selected = selected < 0 ? (key == GLFW.GLFW_KEY_DOWN ? 0 : n - 1)
                            : Math.floorMod(selected + (key == GLFW.GLFW_KEY_DOWN ? 1 : -1), n);
                    ensureVisible(selected);
                    click(2.0f, 0.08f);
                    return true;
                }
                if ((key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER || key == GLFW.GLFW_KEY_SPACE) && selected >= 0) {
                    activate(selected);
                    return true;
                }
                if (key == GLFW.GLFW_KEY_BACKSPACE || key == GLFW.GLFW_KEY_LEFT) {
                    back();
                    return true;
                }
                return true;
            }
        }
        return super.keyPressed(key, scan, mods);
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        if (button != InputConstants.MOUSE_BUTTON_LEFT) return false;
        if (historyOpen) {
            historyOpen = false;
            return true;
        }
        if (inLeave(mx, my)) {
            onClose();
            return true;
        }
        switch (phase) {
            case BEATS -> advance();
            case END -> onClose();
            case CHOICES -> {
                int r = rowAt(mx, my);
                if (r >= 0) activate(r);
            }
        }
        return true;
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double dx, double dy) {
        if (historyOpen) {
            historyScroll += dy * LINE_H * 2;
            return true;
        }
        if (phase == Phase.CHOICES && my >= rowsTop && my < rowsTop + rowsH && rowsTotal > rowsH) {
            firstRow = Mth.clamp(firstRow - (int) Math.signum(dy), 0, maxFirstRow());
            return true;
        }
        if (dy > 0 && my >= py && my < rowsTop) {   // scrolling up over the text: what was said before
            toggleHistory();
            return true;
        }
        return false;
    }

    @Override
    public void onClose() {
        if (historyOpen) {
            historyOpen = false;
            return;
        }
        if (inTopics) {
            back();
            return;
        }
        DialogueClient.leave();
        super.onClose();
    }

    private void toggleHistory() {
        historyOpen = !historyOpen;
        historyScroll = 0;
        click(1.5f, 0.15f);
    }

    private int rowAt(double mx, double my) {
        if (mx < px + PAD || mx > px + pw - PAD || my < rowsTop || my >= rowsTop + rowsH) return -1;
        int y = rowsTop;
        for (int i = firstRow; i < rows.size(); i++) {
            int h = rows.get(i).height();
            if (y + h > rowsTop + rowsH) break;
            if (my >= y && my < y + h) return i;
            y += h + 1;
        }
        return -1;
    }

    private void ensureVisible(int r) {
        if (r < 0) return;
        if (r < firstRow) firstRow = r;
        while (firstRow < r && heightBetween(firstRow, r + 1) > rowsH) firstRow++;
    }

    /** Height of rows [from, to) with their 1px gaps. */
    private int heightBetween(int from, int to) {
        int h = 0;
        for (int i = from; i < to && i < rows.size(); i++) h += rows.get(i).height() + 1;
        return h;
    }

    /** The last useful first row: from it, every remaining row fits. */
    private int maxFirstRow() {
        int k = rows.size();
        while (k > 0 && heightBetween(k - 1, rows.size()) <= rowsH) k--;
        return Math.min(k, Math.max(0, rows.size() - 1));
    }

    private boolean inLeave(double mx, double my) {
        if (!ClientConfig.HINTS.get()) return false;
        return my >= footerY - 1 && my < footerY + 9 && mx >= px + PAD && mx < px + PAD + font.width(leaveText()) + 2;
    }

    // ---------------------------------------------------------------- rendering

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partial) {
        // No blur or dimming: the world stays visible. A soft shade behind the box only.
        int top = Math.max(0, py - 40);
        g.fillGradient(0, top, width, height, 0x00000000, 0x66000000);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partial) {
        if (view == null) return;
        if (mouseX != lastMouseX || mouseY != lastMouseY) {
            if (lastMouseX >= 0) keyboardNav = false;
            lastMouseX = mouseX;
            lastMouseY = mouseY;
        }
        renderBackground(g, mouseX, mouseY, partial);
        g.pose().pushPose();
        if (animateIn) {
            float t = (System.currentTimeMillis() - openedAt) / 160f;
            if (t >= 1) animateIn = false;
            else g.pose().translate(0, (1 - t) * (1 - t) * 10, 0);
        }
        if (historyOpen) renderHistory(g, mouseX, mouseY);
        else renderPanel(g, mouseX, mouseY, partial);
        g.pose().popPose();
        renderNotices(g);
    }

    private void renderPanel(GuiGraphics g, int mouseX, int mouseY, float partial) {
        Page cur = pages.isEmpty() ? null : pages.get(Mth.clamp(page, 0, pages.size() - 1));
        Speaker sp = cur != null && cur.beat().speaker() != null ? cur.beat().speaker() : view.speaker();
        boolean narration = cur != null && cur.beat().kind() != Beat.Kind.SPEECH;
        int accent = sp.color() >= 0 ? 0xFF000000 | sp.color() : DEFAULT_ACCENT;

        // box
        g.fill(px, py, px + pw, py + ph, BG);
        g.renderOutline(px, py, pw, ph, BORDER);
        g.fill(px + 1, py, px + pw - 1, py + 1, narration ? BORDER : accent);

        // name plate
        if (!narration && !sp.name().getString().isEmpty()) {
            int nw = font.width(sp.name()) + 12;
            int nx = px + 6, ny = py - 12;
            g.fill(nx, ny, nx + nw, py, darken(accent, 0.28f) | 0xF0000000);
            g.renderOutline(nx, ny, nw, 13, accent);
            g.drawString(font, sp.name(), nx + 6, ny + 3, lighten(accent, 0.35f), false);
        }

        // portrait (the speaker entity, following the mouse a little)
        if (portrait) {
            Entity e = speakerEntity();
            int bx = px + PAD, by = textY, bh = Math.max(textH, 44);
            g.fill(bx, by, bx + PORTRAIT_W, by + bh, 0x66000000);
            g.renderOutline(bx, by, PORTRAIT_W, bh, 0xFF262B35);
            if (e instanceof LivingEntity le && (cur == null || cur.beat().speaker() == null || narration)) {
                int scale = Math.max(8, (int) ((bh * 0.82) / Math.max(0.6f, le.getBbHeight())));
                InventoryScreen.renderEntityInInventoryFollowsMouse(g, bx + 1, by + 1, bx + PORTRAIT_W - 1, by + bh - 1,
                        scale, 0.0625f, mouseX, mouseY, le);
            }
        }

        // text
        if (cur != null) {
            int shown = phase == Phase.BEATS ? revealed(cur) : Integer.MAX_VALUE;
            int y = textY;
            for (FormattedText line : cur.lines()) {
                int len = TextUtil.length(line);
                FormattedText part = shown >= len ? line : TextUtil.prefix(line, shown);
                g.drawString(font, Language.getInstance().getVisualOrder(part), textX, y, TEXT, true);
                shown -= len;
                if (shown <= 0 && phase == Phase.BEATS) break;
                y += LINE_H;
            }
            // continue marker + progress
            if (phase == Phase.BEATS && pageRevealed()) {
                boolean on = (System.currentTimeMillis() / 450) % 2 == 0 || !ClientConfig.ANIMATIONS.get();
                int ax = px + pw - PAD - 6, ay = textY + textH - 6;
                if (on) {
                    g.fill(ax, ay, ax + 5, ay + 1, accent);
                    g.fill(ax + 1, ay + 1, ax + 4, ay + 2, accent);
                    g.fill(ax + 2, ay + 2, ax + 3, ay + 3, accent);
                }
            }
        }

        // answers
        if (phase == Phase.CHOICES && !rows.isEmpty()) {
            g.fill(px + PAD, rowsTop - GAP / 2 - 1, px + pw - PAD, rowsTop - GAP / 2, 0x22FFFFFF);
            hovered = keyboardNav ? -1 : rowAt(mouseX, mouseY);
            g.enableScissor(px + PAD, rowsTop, px + pw - PAD, rowsTop + rowsH);
            int y = rowsTop;
            for (int i = firstRow; i < rows.size(); i++) {
                Row r = rows.get(i);
                if (y + r.height() > rowsTop + rowsH) break;   // whole rows only
                renderRow(g, r, i, y);
                y += r.height() + 1;
            }
            g.disableScissor();
            if (rowsTotal > rowsH) {   // scrollbar
                int sx = px + pw - PAD - SCROLLBAR_W;
                g.fill(sx, rowsTop, sx + SCROLLBAR_W, rowsTop + rowsH, 0x33FFFFFF);
                int th = Math.max(10, rowsH * rowsH / rowsTotal);
                int max = maxFirstRow();
                int ty = rowsTop + (max == 0 ? 0 : (rowsH - th) * firstRow / max);
                g.fill(sx, ty, sx + SCROLLBAR_W, ty + th, 0xAAFFFFFF);
            }
            int tip = hovered >= 0 ? hovered : selected;
            if (tip >= 0 && tip < rows.size() && hovered >= 0) {
                Row r = rows.get(tip);
                List<Component> lines = new ArrayList<>();
                if (r.clipped()) lines.add(r.full());
                if (r.choice() != null && r.choice().hint() != null) lines.add(r.choice().hint());
                if (!lines.isEmpty()) g.renderComponentTooltip(font, lines, mouseX, mouseY);
            }
        }

        // footer
        if (ClientConfig.HINTS.get()) {
            boolean overLeave = inLeave(mouseX, mouseY);
            g.drawString(font, leaveText(), px + PAD, footerY, overLeave ? 0xFFD0D4DA : HINT, false);
            String right = switch (phase) {
                case BEATS -> (pages.size() > 1 ? (page + 1) + "/" + pages.size() + "   " : "") + "Click: continue   Tab: skip   H: history";
                case CHOICES -> (inTopics ? "Backspace: back   " : "") + (rows.size() > 1 ? "1-" + Math.min(9, rows.size()) + ": answer   " : "") + "H: history   T: chat";
                case END -> "Click to close";
            };
            g.drawString(font, right, px + pw - PAD - font.width(right), footerY, HINT, false);
        }
    }

    private void renderRow(GuiGraphics g, Row r, int i, int y) {
        int x0 = px + PAD, x1 = px + pw - PAD - SCROLLBAR_W - 2;
        boolean waiting = DialogueClient.waiting;
        if (i == hovered || (i == selected && keyboardNav)) g.fill(x0, y, x1, y + r.height(), i == selected && keyboardNav ? ROW_SELECTED : ROW_HOVER);
        Choice c = r.choice();
        Choice.Kind kind = c == null ? (r.type() == RowType.GROUP ? Choice.Kind.TOPIC : Choice.Kind.EXIT) : c.kind();
        boolean enabled = c == null || c.enabled();
        int bar = switch (kind) {
            case QUEST -> QUEST_BAR;
            case TOPIC -> TOPIC_BAR;
            case EXIT -> EXIT_BAR;
            default -> NORMAL_BAR;
        };
        int color = !enabled ? DISABLED_TEXT : switch (kind) {
            case QUEST -> QUEST_TEXT;
            case TOPIC -> TOPIC_TEXT;
            case EXIT -> EXIT_TEXT;
            default -> NORMAL_TEXT;
        };
        if (waiting) color = (color & 0x00FFFFFF) | 0x80000000;
        g.fill(x0, y + 2, x0 + 2, y + r.height() - 2, enabled ? bar : DISABLED_TEXT);
        if (i < 9) g.drawString(font, (i + 1) + ".", x0 + 6, y + ROW_PAD, enabled ? HINT : 0xFF4A4F58, false);
        int ty = y + ROW_PAD;
        for (FormattedCharSequence line : r.lines()) {
            g.drawString(font, line, x0 + 22, ty, color, false);
            ty += LINE_H;
        }
        if (r.type() == RowType.GROUP) g.drawString(font, ">", x1 - 8, y + ROW_PAD, TOPIC_TEXT, false);
        if (c != null && c.badge() != null) {
            int bw = font.width(c.badge());
            g.drawString(font, c.badge(), x1 - bw - 2, y + ROW_PAD, enabled ? BADGE : DISABLED_TEXT, false);
        }
    }

    private void renderNotices(GuiGraphics g) {
        if (DialogueClient.notices.isEmpty() || historyOpen) return;
        long now = System.currentTimeMillis();
        int y = py - 16 - (ClientConfig.POSITION.get() == ClientConfig.Position.TOP ? -ph - 18 : 0);
        for (int i = DialogueClient.notices.size() - 1; i >= 0; i--) {
            DialogueClient.Notice n = DialogueClient.notices.get(i);
            float a = Mth.clamp((n.until() - now) / 600f, 0, 1);
            int w = font.width(n.text()) + 10;
            int x = px + pw - w;
            int alpha = (int) (a * 0xE0);
            g.fill(x, y - 2, x + w, y + 10, (alpha << 24) | 0x101318);
            g.drawString(font, n.text(), x + 5, y, ((int) (a * 255) << 24) | 0xE8E8E8, false);
            y -= 14;
        }
    }

    private void renderHistory(GuiGraphics g, int mouseX, int mouseY) {
        int hx = px, hw = pw;
        int hy = Math.max(16, (int) (height * 0.18)), hb = height - BOTTOM_MARGIN;
        g.fill(hx, hy, hx + hw, hb, 0xF00C0E12);
        g.renderOutline(hx, hy, hw, hb - hy, BORDER);
        g.drawString(font, "Conversation so far", hx + PAD, hy + 6, DEFAULT_ACCENT, false);
        String hint = "H / Esc: back";
        g.drawString(font, hint, hx + hw - PAD - font.width(hint), hy + 6, HINT, false);
        int top = hy + 20, bottom = hb - PAD, w = hw - 2 * PAD - 6;

        List<FormattedCharSequence> lines = new ArrayList<>();
        List<Integer> colors = new ArrayList<>();
        List<DialogueClient.Entry> all = new ArrayList<>(DialogueClient.history);
        // the current step's text, up to the page being read
        for (int i = 0; !DialogueClient.beatsCommitted && i < pages.size() && (phase != Phase.BEATS || i <= page); i++) {
            Page p = pages.get(i);
            if (p.indexInBeat() == 0) all.add(new DialogueClient.Entry(p.beat().speaker() != null ? p.beat().speaker() : view.speaker(), p.beat().text(), p.beat().kind(), false));
        }
        for (DialogueClient.Entry e : all) {
            Component text;
            int color;
            if (e.choice()) {
                text = Component.literal("» ").append(e.text());
                color = CHOICE_ECHO;
            } else if (e.kind() == Beat.Kind.SPEECH && e.speaker() != null && !e.speaker().name().getString().isEmpty()) {
                int acc = e.speaker().color() >= 0 ? 0xFF000000 | e.speaker().color() : DEFAULT_ACCENT;
                text = Component.empty().append(e.speaker().name().copy().withStyle(st -> st.withColor(acc & 0xFFFFFF))).append(": ").append(e.text());
                color = TEXT;
            } else {
                text = e.kind() == Beat.Kind.NARRATION ? e.text().copy().withStyle(ChatFormatting.ITALIC) : e.text().copy();
                color = e.kind() == Beat.Kind.NARRATION ? NARRATION : NOTE;
            }
            for (FormattedCharSequence l : font.split(text, w)) {
                lines.add(l);
                colors.add(color);
            }
            lines.add(FormattedCharSequence.EMPTY);
            colors.add(TEXT);
        }
        int total = lines.size() * LINE_H, visible = bottom - top;
        double maxScroll = Math.max(0, total - visible);
        historyScroll = Mth.clamp(historyScroll, 0, maxScroll);   // 0 = newest at the bottom
        g.enableScissor(hx + 1, top, hx + hw - 1, bottom);
        int y = top + (int) (Math.min(0, visible - total) + historyScroll);
        if (total < visible) y = top;
        for (int i = 0; i < lines.size(); i++, y += LINE_H) {
            if (y + LINE_H < top || y > bottom) continue;
            g.drawString(font, lines.get(i), hx + PAD, y, colors.get(i), true);
        }
        g.disableScissor();
        if (maxScroll > 0) {
            int sx = hx + hw - PAD - SCROLLBAR_W;
            g.fill(sx, top, sx + SCROLLBAR_W, bottom, 0x33FFFFFF);
            int th = Math.max(10, visible * visible / total);
            int ty = top + (int) ((visible - th) * (1 - historyScroll / maxScroll));
            g.fill(sx, ty, sx + SCROLLBAR_W, ty + th, 0xAAFFFFFF);
        }
    }

    // ---------------------------------------------------------------- helpers

    private Component leaveText() {
        return Component.literal("[Esc] Leave");
    }

    @Nullable
    private Entity speakerEntity() {
        Minecraft mc = Minecraft.getInstance();
        if (view == null || mc.level == null || view.speaker().entityId() < 0) return null;
        return mc.level.getEntity(view.speaker().entityId());
    }

    private int revealed(Page p) {
        if (revealAll) return Integer.MAX_VALUE;
        int cps = ClientConfig.TEXT_SPEED.get().charsPerSecond;
        if (cps <= 0) return Integer.MAX_VALUE;
        return (int) ((System.currentTimeMillis() - pageStart) * cps / 1000);
    }

    private boolean pageRevealed() {
        if (pages.isEmpty()) return true;
        Page p = pages.get(Mth.clamp(page, 0, pages.size() - 1));
        return revealed(p) >= p.chars();
    }

    private void click(float pitch, float volume) {
        if (ClientConfig.SOUNDS.get())
            Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK.value(), pitch, volume));
    }

    private void narrateCurrent() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.options.narrator().get() == NarratorStatus.OFF || pages.isEmpty() || page >= pages.size()) return;
        Page p = pages.get(page);
        if (p.indexInBeat() != 0) return;
        Speaker s = p.beat().speaker() != null ? p.beat().speaker() : view.speaker();
        Component line = p.beat().kind() == Beat.Kind.SPEECH && !s.name().getString().isEmpty()
                ? Component.empty().append(s.name()).append(": ").append(p.beat().text()) : p.beat().text();
        mc.getNarrator().sayNow(line);
    }

    private void narrateChoices() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.options.narrator().get() == NarratorStatus.OFF) return;
        MutableComponent all = Component.literal("Answers: ");
        for (int i = 0; i < rows.size(); i++) all.append((i + 1) + ", ").append(rows.get(i).full()).append(". ");
        mc.getNarrator().sayNow(all);
    }

    private static int darken(int argb, float f) {
        int r = (int) (((argb >> 16) & 255) * f), gg = (int) (((argb >> 8) & 255) * f), b = (int) ((argb & 255) * f);
        return (r << 16) | (gg << 8) | b;
    }

    private static int lighten(int argb, float f) {
        int r = (argb >> 16) & 255, gg = (argb >> 8) & 255, b = argb & 255;
        r += (int) ((255 - r) * f);
        gg += (int) ((255 - gg) * f);
        b += (int) ((255 - b) * f);
        return 0xFF000000 | (r << 16) | (gg << 8) | b;
    }

    @Override
    public Component getNarrationMessage() {
        if (pages.isEmpty() || page >= pages.size()) return super.getNarrationMessage();
        return pages.get(page).beat().text();
    }
}
