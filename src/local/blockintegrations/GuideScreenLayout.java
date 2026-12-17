package local.blockintegrations;

import Vystorm.vystorm_core.lang.Lang;
import Vystorm.vystorm_core.screen.ScreenLayout;
import Vystorm.vystorm_core.screen.ScreenWidget;
import java.util.ArrayList;
import java.util.List;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;

/** Layout of the building guide screen of {@link GuideScreen}: positions of tabs, list, picture, text and legend for a view size. Any thread (pure computation). */
final class GuideScreenLayout {
    private GuideScreenLayout() {}

    /** GuideScreen.Legend lines of a guide entry in a language; vanilla names stay translation keys the client resolves. */
    static GuideScreen.Legend legend(GuideLegend.Legend legend, Lang lang, String language) {
        if (legend == null) return null;
        List<GuideScreen.LegendLine> lines = new ArrayList<>();
        for (GuideLegend.Row row : legend.rows()) {
            String note = row.note() == null ? null : lang.plain(language, row.note().textKey());
            if (row.label() != null) {
                String own = lang.plain(language, row.label().textKey());
                lines.add(new GuideScreen.LegendLine(row.swatch(), row.icon(), row.count() + "× ", Component.text(own), own, true, note));
            } else {
                lines.add(new GuideScreen.LegendLine(row.swatch(), row.icon(), row.count() + "× ",
                        Component.translatable(row.translationKey(), row.english()), row.english(), false, note));
            }
        }
        String title = legend.number() > 0 ? lang.plain(language, "guide.legend.title-number", "number", legend.number())
                : lang.plain(language, "guide.legend.title");
        return new GuideScreen.Legend(title, List.copyOf(lines), lang.plain(language, "guide.legend.more"));
    }

    /**
     * The screen for a view of {@code viewWidth} x {@code viewHeight} panel units at UI scale {@code s}: header with
     * title and Close, a row of tabs, the list, the picture with the text beside and below it, and a footer with Back,
     * More options and the text scroll buttons. Text scrolls by whole lines of the page ({@code model.offset}).
     */
    static GuideScreen.Built layout(double viewWidth, double viewHeight, double s, GuideScreen.Model model) {
        double w = Math.max(1.4, Math.min(viewWidth * 0.92, 2.5 * s)), h = Math.max(0.9, viewHeight * 0.84);
        List<ScreenWidget> widgets = new ArrayList<>();
        GuideScreen.Texts texts = model.texts();
        double closeW = 0.2 * s, head = 0.1 * s, foot = 0.1 * s;
        widgets.add(ScreenWidget.label("title", GuideScreen.MARGIN, 0.02 * s, w - 2 * GuideScreen.MARGIN - closeW - 0.02, 0.06 * s,
                Component.text(texts.title()).color(TextColor.color(GuideScreen.TEXT_COLOUR)).decorate(TextDecoration.BOLD)).withAlign(ScreenWidget.Align.START));
        widgets.add(ScreenWidget.button("close", w - GuideScreen.MARGIN - closeW, 0.02 * s, closeW, 0.06 * s, texts.close()).withTextHeight(0.034 * s));
        widgets.add(ScreenWidget.fill("line", 0, head, w, 0.004 * s, 0xFF343B47));

        // tabs
        double tabY = head + 0.02 * s, tabH = 0.065 * s;
        int tabCount = Math.max(1, model.tabs().size());
        double tabGap = 0.015 * s, tabW = Math.min(0.5 * s, (w - 2 * GuideScreen.MARGIN - (tabCount - 1) * tabGap) / tabCount);
        for (int i = 0; i < model.tabs().size(); i++) {
            widgets.add(ScreenWidget.button("tab:" + i, GuideScreen.MARGIN + i * (tabW + tabGap), tabY, tabW, tabH, model.tabs().get(i))
                    .withTextHeight(0.036 * s).withSelected(i == model.tab()));
        }

        double bodyTop = tabY + tabH + 0.025 * s, bodyBottom = h - foot - 0.02 * s, bodyH = bodyBottom - bodyTop;
        // list
        double listW = Math.min(0.56 * s, w * 0.3), rowH = GuideScreen.ROW * s, step = rowH + GuideScreen.ROW_GAP * s;
        int fit = Math.max(1, (int) Math.floor((bodyH + GuideScreen.ROW_GAP * s) / step));
        List<String> entries = model.entries();
        boolean paged = entries.size() > fit;
        int rows = paged ? Math.max(1, fit - 1) : entries.size();
        int listOffset = Math.max(0, Math.min(model.listOffset(), Math.max(0, entries.size() - rows)));
        if (paged && model.entry() >= 0 && (model.entry() < listOffset || model.entry() >= listOffset + rows) && model.listOffset() == 0)
            listOffset = Math.max(0, Math.min(model.entry(), entries.size() - rows));
        for (int k = 0; k < rows && listOffset + k < entries.size(); k++) {
            int i = listOffset + k;
            widgets.add(ScreenWidget.button("entry:" + i, GuideScreen.MARGIN, bodyTop + k * step, listW, rowH, entries.get(i))
                    .withTextHeight(0.032 * s).withAlign(ScreenWidget.Align.START).withSelected(i == model.entry()));
        }
        boolean moreListBelow = listOffset + rows < entries.size();
        if (paged) {
            double y = bodyTop + rows * step, half = (listW - 0.01) / 2;
            widgets.add(ScreenWidget.button("list-up", GuideScreen.MARGIN, y, half, rowH, texts.up()).withEnabled(listOffset > 0).withTextHeight(0.032 * s));
            widgets.add(ScreenWidget.button("list-down", GuideScreen.MARGIN + half + 0.01, y, half, rowH, texts.down()).withEnabled(moreListBelow).withTextHeight(0.032 * s));
        }

        // detail pane
        GuideBook.Page page = model.page();
        double x = GuideScreen.MARGIN * 2 + listW, paneW = w - x - GuideScreen.MARGIN;
        widgets.add(ScreenWidget.fill("pane", x - GuideScreen.MARGIN / 2, bodyTop - 0.01 * s, paneW + GuideScreen.MARGIN, bodyH + 0.02 * s, 0x60252A33));
        widgets.add(ScreenWidget.label("name", x, bodyTop, paneW, 0.055 * s,
                Component.text(page.title()).color(TextColor.color(page.color())).decorate(TextDecoration.BOLD)).withAlign(ScreenWidget.Align.START));
        double top = bodyTop + 0.07 * s, line = GuideScreen.TEXT * s, lineStep = line * 1.2;
        double besideX = x, besideW = paneW, besideBottom = top;
        boolean picture = page.picture() != null;
        if (picture) {
            GuideScreen.Legend legend = model.legend();
            double legendW = legend == null ? 0 : Math.min(LEGEND_WIDTH * s, paneW * 0.3), legendGap = legend == null ? 0 : GuideScreen.MARGIN * 0.75;
            double pictureX = x + legendW + legendGap, room = paneW - legendW - legendGap;
            double pictureW = Math.min(room * (legend == null ? 0.58 : 0.62), (bodyBottom - top) * 384 / 254.0), pictureH = pictureW * 254 / 384.0;
            widgets.add(ScreenWidget.map(GuideScreen.MAP_ID, pictureX, top, pictureW, pictureH, new ScreenWidget.MapGrid(GuideScreen.PICTURE_COLUMNS, GuideScreen.PICTURE_ROWS),
                    Component.text(texts.placeholder()).color(TextColor.color(GuideScreen.MUTED))));
            if (legend != null) legend(widgets, legend, x, top, legendW, pictureH, s);
            besideX = pictureX + pictureW + GuideScreen.MARGIN * 0.75;
            besideW = x + paneW - besideX;
            besideBottom = top + pictureH;
            if (besideW < MIN_BESIDE * s) {
                // no useful column beside the picture: the text starts below picture and legend
                besideW = 0;
                besideBottom = top;
                top = top + pictureH + 0.02 * s;
            }
        }
        // text: first the column beside the picture, then the full width below it
        List<GuideBook.Line> lines = page.lines();
        int offset = Math.max(0, Math.min(model.offset(), Math.max(0, lines.size() - 1)));
        double y = top;
        int k = 0, paragraph = offset;
        boolean cut = false;
        while (paragraph < lines.size() && !cut) {
            GuideBook.Line text = lines.get(paragraph);
            boolean beside = picture && y + line <= besideBottom;
            double lx = beside ? besideX : x, lw = beside ? besideW : paneW;
            List<String> wrapped = wrap(text.text(), lw, line);
            // a paragraph that does not fit beside the picture any more starts below it
            if (beside && y + wrapped.size() * lineStep > besideBottom + 0.001 && wrapped.size() > 1
                    && y + 2 * lineStep > besideBottom) {
                y = Math.max(y, besideBottom + 0.01 * s);
                continue;
            }
            for (int n = 0; n < wrapped.size(); n++) {
                String part = wrapped.get(n);
                boolean stillBeside = picture && y + line <= besideBottom;
                if (beside && !stillBeside) {
                    // rest of this paragraph below the picture, wrapped to the full width
                    List<String> rest = wrap(String.join(" ", wrapped.subList(n, wrapped.size())), paneW, line);
                    y = Math.max(y, besideBottom + 0.01 * s);
                    for (String below : rest) {
                        if (y + line > bodyBottom) { cut = true; break; }
                        widgets.add(textLabel("t" + k++, x, y, paneW, line, below, text.heading()));
                        y += lineStep;
                    }
                    break;
                }
                if (y + line > bodyBottom) { cut = true; break; }
                widgets.add(textLabel("t" + k++, lx, y, lw, line, part, text.heading()));
                y += lineStep;
            }
            if (!cut) {
                paragraph++;
                y += line * 0.35;
                if (picture && y > besideBottom - line && y < besideBottom + 0.01 * s) y = besideBottom + 0.01 * s;
            }
        }
        boolean moreBelow = paragraph < lines.size();

        // footer
        double bw = 0.34 * s, bh = 0.07 * s, by = h - foot + 0.01 * s;
        widgets.add(ScreenWidget.fill("line2", 0, h - foot - 0.01 * s, w, 0.004 * s, 0xFF343B47));
        widgets.add(ScreenWidget.button("back", GuideScreen.MARGIN, by, bw, bh, texts.back()).withTextHeight(0.036 * s));
        widgets.add(ScreenWidget.button("more", GuideScreen.MARGIN + bw + 0.02 * s, by, bw * 1.25, bh, texts.more()).withTextHeight(0.036 * s)
                .withFill(ScreenWidget.FILL_NONE).withHighlight(0xF03A4352));
        if (offset > 0 || moreBelow) {
            double sw = 0.26 * s;
            widgets.add(ScreenWidget.button("down", w - GuideScreen.MARGIN - sw, by, sw, bh, texts.down()).withEnabled(moreBelow).withTextHeight(0.036 * s));
            widgets.add(ScreenWidget.button("up", w - GuideScreen.MARGIN - 2 * sw - 0.02 * s, by, sw, bh, texts.up()).withEnabled(offset > 0).withTextHeight(0.036 * s));
        }
        return new GuideScreen.Built(new ScreenLayout(w, h, widgets), moreBelow, moreListBelow, picture);
    }

    /** GuideScreen.Legend column width (times the UI scale), its row height, and the narrowest text column kept beside the picture. */
    static final double LEGEND_WIDTH = 0.46, LEGEND_ROW = 0.056, LEGEND_TEXT = 0.028, LEGEND_TEXT_SMALL = 0.023, MIN_BESIDE = 0.3;

    /**
     * True when {@code text} fits a START-aligned label {@code width} wide at line height {@code line} without Core
     * shrinking it: Core keeps a side padding of min(0.02, 5 %) and fills at most 96 % of the rest.
     */
    static boolean fits(String text, double width, double line) {
        double room = (width - 2 * Math.min(0.02, width * 0.05)) * 0.96;
        return textWidth(text) * (1.0 / 40) * (line / 0.25 * 0.8) <= room;
    }

    /**
     * The legend left of the picture: heading, then per block a colour swatch (the picture's colour), the block as an
     * icon and "2× Name". Rows that do not fit into the picture's height give way to one "+N more" line.
     */
    static void legend(List<ScreenWidget> widgets, GuideScreen.Legend legend, double x, double top, double width, double height, double s) {
        double rowH = LEGEND_ROW * s, line = LEGEND_TEXT * s, headH = 0.045 * s;
        widgets.add(ScreenWidget.label("legend-title", x, top, width, headH,
                Component.text(legend.title()).color(TextColor.color(GuideScreen.ACCENT)).decorate(TextDecoration.BOLD))
                .withAlign(ScreenWidget.Align.START).withTextHeight(0.032 * s));
        double y = top + headH + 0.008 * s;
        int fit = Math.max(1, (int) Math.floor((top + height - y) / rowH));
        List<GuideScreen.LegendLine> lines = legend.lines();
        int shown = lines.size() <= fit ? lines.size() : Math.max(0, fit - 1);
        double swatch = 0.026 * s, icon = 0.044 * s, gap = 0.008 * s;
        for (int i = 0; i < shown; i++) {
            GuideScreen.LegendLine row = lines.get(i);
            double ry = y + i * rowH;
            widgets.add(ScreenWidget.fill("legend-swatch:" + i, x, ry + (rowH - swatch) / 2, swatch, swatch, 0xFF000000 | row.swatch()));
            widgets.add(ScreenWidget.icon("legend-icon:" + i, x + swatch + gap, ry + (rowH - icon) / 2, icon, icon, row.icon()));
            double tx = x + swatch + icon + 2 * gap, tw = x + width - tx;
            double small = LEGEND_TEXT_SMALL * s, half = rowH / 2;
            if (fits(row.estimate(), tw, line) || fits(row.estimate(), tw, small)) {
                double size = fits(row.estimate(), tw, line) ? line : small;
                widgets.add(ScreenWidget.label("legend:" + i, tx, ry, tw, rowH, row.text()).withAlign(ScreenWidget.Align.START).withTextHeight(size));
                continue;
            }
            // two smaller lines: the name (an own name wrapped at a word), then the rest of it and the note
            Component first, second;
            String rest = row.note() == null ? "" : "(" + row.note() + ")";
            if (row.plainName()) {
                List<String> parts = wrap(row.count() + row.nameEstimate(), (tw - 2 * Math.min(0.02, tw * 0.05)) * 0.96, small);
                String head = parts.getFirst();
                String tail = String.join(" ", parts.subList(1, parts.size()));
                first = Component.text(head.substring(0, Math.min(head.length(), row.count().length()))).color(TextColor.color(GuideScreen.MUTED))
                        .append(Component.text(head.substring(Math.min(head.length(), row.count().length()))).color(TextColor.color(GuideScreen.TEXT_COLOUR)));
                second = Component.text(tail).color(TextColor.color(GuideScreen.TEXT_COLOUR));
                if (!rest.isEmpty()) second = tail.isEmpty() ? Component.text(rest).color(TextColor.color(GuideScreen.MUTED))
                        : second.append(Component.text(" " + rest).color(TextColor.color(GuideScreen.MUTED)));
            } else {
                first = Component.text(row.count()).color(TextColor.color(GuideScreen.MUTED)).append(row.name().color(TextColor.color(GuideScreen.TEXT_COLOUR)));
                second = Component.text(rest).color(TextColor.color(GuideScreen.MUTED));
            }
            widgets.add(ScreenWidget.label("legend:" + i, tx, ry, tw, half, first).withAlign(ScreenWidget.Align.START).withTextHeight(small));
            if (!net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer.plainText().serialize(second).isBlank())
                widgets.add(ScreenWidget.label("legend:" + i + ":2", tx, ry + half, tw, half, second).withAlign(ScreenWidget.Align.START).withTextHeight(small));
        }
        if (shown < lines.size()) {
            String more = legend.more().replace("{count}", Integer.toString(lines.size() - shown));
            widgets.add(ScreenWidget.label("legend-more", x, y + shown * rowH, width, rowH,
                    Component.text(more).color(TextColor.color(GuideScreen.MUTED))).withAlign(ScreenWidget.Align.START).withTextHeight(line));
        }
    }

    static ScreenWidget textLabel(String id, double x, double y, double width, double height, String text, boolean heading) {
        Component component = Component.text(text).color(TextColor.color(heading ? GuideScreen.ACCENT : GuideScreen.TEXT_COLOUR));
        if (heading) component = component.decorate(TextDecoration.BOLD);
        return ScreenWidget.label(id, x, y, width, height, component).withAlign(ScreenWidget.Align.START);
    }

    /** Word wrap by Core's text width estimate (the same numbers Core uses to shrink text that is too wide). */
    static List<String> wrap(String text, double width, double lineHeight) {
        double perPx = (1.0 / 40) * (lineHeight / 0.25 * 0.8);
        List<String> out = new ArrayList<>();
        for (String paragraph : text.split("\n", -1)) {
            if (paragraph.isBlank()) continue;
            StringBuilder current = new StringBuilder();
            for (String word : paragraph.strip().split(" +")) {
                String candidate = current.isEmpty() ? word : current + " " + word;
                if (textWidth(candidate) * perPx > width && !current.isEmpty()) {
                    out.add(current.toString());
                    current = new StringBuilder(word);
                } else {
                    current = new StringBuilder(candidate);
                }
            }
            if (!current.isEmpty()) out.add(current.toString());
        }
        if (out.isEmpty()) out.add("");
        return out;
    }

    /** Core's estimate of a text's width in font pixels ({@code ScreenRuntime.textWidth}, internal there). */
    static int textWidth(String text) {
        int px = 2;
        for (int i = 0; i < text.length(); i++) {
            char ch = text.charAt(i);
            if ("il!.,:;'|`".indexOf(ch) >= 0) px += 2;
            else if (ch == 'I' || ch == 't' || ch == ' ') px += 4;
            else if (ch == 'f' || ch == 'k' || ch == '(' || ch == ')') px += 5;
            else px += 6;
        }
        return px;
    }
}
