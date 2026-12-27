package com.jy.notewatermark;

import java.io.UnsupportedEncodingException;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Shared HTML for exported notes and the offline library index. Every page is
 * self-contained: no network requests, paper-and-ink tokens matching the app, a dark
 * scheme that follows the reader's system, print rules, and a small search/filter script
 * for the archive index. Plain Java so titles and notes can be checked on a desktop JVM.
 */
final class ExportHtml {
    private ExportHtml() { }

    static final class Meta {
        final String title, locationLabel, location, created, updated;
        final List<String> tags;

        Meta(String title, String locationLabel, String location, List<String> tags,
             String created, String updated) {
            this.title = title;
            this.locationLabel = locationLabel;
            this.location = location;
            this.tags = tags == null ? Collections.<String>emptyList() : tags;
            this.created = created == null || created.isEmpty() ? "-" : created;
            this.updated = updated == null || updated.isEmpty() ? "-" : updated;
        }
    }

    static final class IndexEntry {
        final String title, folder, href, updatedText, tags;
        final long updated;

        IndexEntry(String title, String folder, String href, long updated, String updatedText,
                   String tags) {
            this.title = title == null ? "" : title;
            this.folder = folder == null ? "" : folder;
            this.href = href == null ? "" : href;
            this.updated = updated;
            this.updatedText = updatedText == null ? "" : updatedText;
            this.tags = tags == null ? "" : tags;
        }
    }

    static final class IndexFolder {
        final String path, name;
        final int depth, count;

        IndexFolder(String path, String name, int depth, int count) {
            this.path = path;
            this.name = name;
            this.depth = depth;
            this.count = count;
        }
    }

    // --------------------------------------------------------------- public API

    /** Back-link from a note inside {@code directory} to the archive's index.html. */
    static String indexHref(String directory) {
        int depth = 0;
        if (directory != null) {
            for (int i = 0; i < directory.length(); i++) {
                if (directory.charAt(i) == '/') depth++;
            }
            if (!directory.isEmpty()) depth++;
        }
        StringBuilder href = new StringBuilder();
        for (int i = 0; i < depth; i++) href.append("../");
        return href.append("index.html").toString();
    }

    /** Percent-encodes an archive path, keeping slashes as path separators. */
    static String encodePath(String path) {
        if (path == null) return "";
        StringBuilder out = new StringBuilder(path.length() + 16);
        String[] parts = path.split("/", -1);
        for (int p = 0; p < parts.length; p++) {
            if (p > 0) out.append('/');
            String part = parts[p];
            if (part.isEmpty()) continue;
            try {
                out.append(URLEncoder.encode(part, "UTF-8")
                        .replace("+", "%20").replace("%7E", "~"));
            } catch (UnsupportedEncodingException impossible) {
                out.append(part);
            }
        }
        return out.toString();
    }

    /**
     * Folds direct note counts per archive directory into a preorder list with subtree
     * counts, mirroring the nested notebook hierarchy in the archive.
     */
    private static final class FolderNode {
        final String path, name;
        final int depth;
        final List<FolderNode> children = new ArrayList<FolderNode>();
        int direct;

        FolderNode(String path, String name, int depth) {
            this.path = path;
            this.name = name;
            this.depth = depth;
        }
    }

    static List<IndexFolder> folderTree(Map<String, Integer> directCounts) {
        Map<String, FolderNode> byPath = new LinkedHashMap<String, FolderNode>();
        List<FolderNode> normal = new ArrayList<FolderNode>(), unfiled = new ArrayList<FolderNode>(),
                other = new ArrayList<FolderNode>(), recycled = new ArrayList<FolderNode>();
        List<FolderNode> roots = new ArrayList<FolderNode>();

        if (directCounts != null) {
            for (Map.Entry<String, Integer> entry : directCounts.entrySet()) {
                String full = entry.getKey() == null ? "" : entry.getKey().trim();
                if (full.isEmpty()) full = "未分类";
                int count = entry.getValue() == null ? 0 : entry.getValue();
                String[] parts = full.split("/");
                FolderNode parent = null;
                StringBuilder joined = new StringBuilder();
                for (String raw : parts) {
                    String part = raw.trim();
                    if (part.isEmpty()) continue;
                    if (joined.length() > 0) joined.append('/');
                    joined.append(part);
                    String path = joined.toString();
                    FolderNode node = byPath.get(path);
                    if (node == null) {
                        node = new FolderNode(path, part, parent == null ? 0 : parent.depth + 1);
                        byPath.put(path, node);
                        if (parent != null) parent.children.add(node);
                        else if ("回收站".equals(part)) recycled.add(node);
                        else if ("未分类".equals(part)) unfiled.add(node);
                        else if ("其他".equals(part)) other.add(node);
                        else normal.add(node);
                    }
                    parent = node;
                }
                if (parent != null) parent.direct += count;
            }
        }
        roots.addAll(normal);
        roots.addAll(unfiled);
        roots.addAll(other);
        roots.addAll(recycled);

        List<IndexFolder> result = new ArrayList<IndexFolder>();
        for (FolderNode root : roots) appendFolder(root, result);
        return result;
    }

    private static int subtreeCount(FolderNode node) {
        int count = node.direct;
        for (FolderNode child : node.children) count += subtreeCount(child);
        return count;
    }

    private static void appendFolder(FolderNode node, List<IndexFolder> out) {
        int count = subtreeCount(node);
        if (count <= 0) return;
        out.add(new IndexFolder(node.path, node.name, node.depth, count));
        for (FolderNode child : node.children) appendFolder(child, out);
    }

    /** A self-contained, print-friendly reading page for one note. */
    static String noteDocument(Meta meta, String body, String indexHref) {
        StringBuilder tags = new StringBuilder();
        for (String tag : meta.tags) {
            if (tag == null || tag.trim().isEmpty()) continue;
            tags.append("<span class=\"tag\">").append(esc(tag.trim())).append("</span>");
        }
        StringBuilder chips = new StringBuilder();
        if (tags.length() > 0) chips.append("<div class=\"chips\">").append(tags).append("</div>");
        String location = meta.location == null ? "" : meta.location.replace("/", " / ");
        String created = "-".equals(meta.created) ? ""
                : "<div><dt>创建</dt><dd>" + esc(meta.created) + "</dd></div>";
        String updated = "-".equals(meta.updated) ? ""
                : "<div><dt>修改</dt><dd>" + esc(meta.updated) + "</dd></div>";
        String back = indexHref == null || indexHref.isEmpty() ? "" : indexHref;
        String backLink = back.isEmpty() ? "" : "<a class=\"back\" href=\"" + attr(back) + "\">← 返回笔记库</a>";
        String mark = back.isEmpty() ? "<span class=\"brand static\">" : "<a class=\"brand\" href=\"" + attr(back) + "\">";
        String markEnd = back.isEmpty() ? "</span>" : "</a>";
        StringBuilder sb = new StringBuilder(16000);
        sb.append("<!doctype html>\n<html lang=\"zh-CN\">\n<head>\n")
                .append("<meta charset=\"utf-8\">\n")
                .append("<meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">\n")
                .append("<meta name=\"color-scheme\" content=\"light dark\">\n")
                .append("<meta name=\"generator\" content=\"素笺 note-watermark\">\n")
                .append("<title>").append(esc(meta.title)).append(" · 素笺</title>\n")
                .append("<style>\n").append(varsCss()).append(noteCss()).append("</style>\n")
                .append("</head>\n<body>\n<header class=\"bar\">")
                .append(mark).append("<span class=\"mark\">笺</span><span class=\"brand-name\">素笺</span>").append(markEnd)
                .append(backLink).append("</header>\n")
                .append("<main class=\"sheet\">\n<header class=\"meta-head\">\n")
                .append("<p class=\"eyebrow\">").append(esc(meta.locationLabel)).append(" · ")
                .append(esc(location)).append("</p>\n")
                .append("<h1>").append(esc(meta.title)).append("</h1>\n")
                .append(chips)
                .append("<dl class=\"meta\">").append(created).append(updated).append("</dl>\n")
                .append("</header>\n<article class=\"note-body\">\n").append(body == null ? "" : body)
                .append("\n</article>\n<footer class=\"foot\"><span>素笺 · 纸墨阅读</span><span>离线自包含页面</span></footer>\n")
                .append("</main>\n</body>\n</html>\n");
        return sb.toString();
    }

    /**
     * The offline library index: folder tree, search, sort and a reading list. All data
     * and code are inline so the archive works from a file manager with no network.
     */
    static String archiveIndex(String appLabel, String exportedTime,
            Map<String, Integer> directCounts, List<IndexEntry> entries,
            int skippedEncrypted, int plainOnly, int attachments, boolean cancelled) {
        List<IndexFolder> folders = folderTree(directCounts);
        List<IndexEntry> safeEntries = entries == null ? Collections.<IndexEntry>emptyList() : entries;
        String label = appLabel == null || appLabel.isEmpty() ? "笔记" : appLabel;
        int folderCount = 0;
        for (IndexFolder folder : folders) if (folder.depth == 0) folderCount++;

        StringBuilder folderButtons = new StringBuilder();
        folderButtons.append("<button type=\"button\" class=\"folder active\" data-path=\"\">")
                .append(folderGlyph())
                .append("<span class=\"fname\">全部").append(esc(label)).append("</span>")
                .append("<span class=\"fcount\">").append(safeEntries.size()).append("</span></button>\n");
        StringBuilder options = new StringBuilder();
        options.append("<option value=\"\">全部").append(esc(label)).append("（")
                .append(safeEntries.size()).append("）</option>\n");
        for (IndexFolder folder : folders) {
            if (folder.count <= 0) continue;
            folderButtons.append("<button type=\"button\" class=\"folder\" data-path=\"")
                    .append(attr(folder.path)).append("\" style=\"--d:").append(folder.depth).append("\">")
                    .append(folderGlyph())
                    .append("<span class=\"fname\">").append(esc(folder.name)).append("</span>")
                    .append("<span class=\"fcount\">").append(folder.count).append("</span></button>\n");
            options.append("<option value=\"").append(attr(folder.path)).append("\">")
                    .append(repeat("　", Math.min(folder.depth, 4))).append(esc(folder.name))
                    .append("（").append(folder.count).append("）</option>\n");
        }

        StringBuilder json = new StringBuilder(64 + safeEntries.size() * 96);
        json.append("{\"notes\":[");
        for (int i = 0; i < safeEntries.size(); i++) {
            IndexEntry entry = safeEntries.get(i);
            if (i > 0) json.append(',');
            json.append("{\"t\":\"").append(jsonString(entry.title))
                    .append("\",\"f\":\"").append(jsonString(entry.folder))
                    .append("\",\"h\":\"").append(jsonString(entry.href))
                    .append("\",\"u\":").append(entry.updated)
                    .append(",\"s\":\"").append(jsonString(entry.updatedText))
                    .append("\",\"g\":\"").append(jsonString(entry.tags)).append("\"}");
        }
        json.append("]}");

        StringBuilder pills = new StringBuilder();
        pills.append(pill(safeEntries.size() + " 条笔记"))
                .append(pill(folderCount + " 个笔记库"));
        if (attachments > 0) pills.append(pill("附件 " + attachments));
        if (skippedEncrypted > 0) pills.append(pill("已跳过 " + skippedEncrypted + " 条加密", "warn"));
        if (plainOnly > 0) pills.append(pill("仅文本 " + plainOnly + " 条", "warn"));
        String notice = cancelled
                ? "<div class=\"notice\">导出在完成前取消；下方是已经写出的笔记。</div>"
                : "";

        StringBuilder sb = new StringBuilder(24000 + safeEntries.size() * 80);
        sb.append("<!doctype html>\n<html lang=\"zh-CN\">\n<head>\n")
                .append("<meta charset=\"utf-8\">\n")
                .append("<meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">\n")
                .append("<meta name=\"color-scheme\" content=\"light dark\">\n")
                .append("<meta name=\"generator\" content=\"素笺 note-watermark\">\n")
                .append("<title>").append(esc(label)).append("库 · 素笺</title>\n")
                .append("<style>\n").append(varsCss()).append(indexCss()).append("</style>\n")
                .append("</head>\n<body>\n<header class=\"hero\">\n")
                .append("<div class=\"hero-top\"><div class=\"brand static\"><span class=\"mark\">笺</span>")
                .append("<span class=\"brand-name\">素笺</span></div>")
                .append("<button type=\"button\" id=\"theme\" class=\"ghost\" aria-label=\"切换深浅色\">深浅色</button></div>\n")
                .append("<p class=\"eyebrow\">素笺 · 导出笔记库</p>\n")
                .append("<h1>ColorOS ").append(esc(label)).append("</h1>\n")
                .append("<p class=\"sub\">共 ").append(safeEntries.size()).append(" 条 · 导出于 ")
                .append(esc(exportedTime)).append(" · 离线可搜索</p>\n")
                .append("<div class=\"pills\">").append(pills).append("</div>\n")
                .append(notice)
                .append("</header>\n<div class=\"layout\">\n")
                .append("<aside class=\"sidebar\" aria-label=\"笔记库\"><p class=\"side-title\">笔记库</p>\n")
                .append(folderButtons).append("</aside>\n")
                .append("<main class=\"content\">\n")
                .append("<div class=\"toolbar\"><div class=\"search-wrap\">")
                .append(searchGlyph())
                .append("<input id=\"q\" type=\"search\" placeholder=\"搜索标题、笔记库或标签…\" autocomplete=\"off\" spellcheck=\"false\" aria-label=\"搜索笔记\">")
                .append("<kbd>/</kbd><button type=\"button\" id=\"clear\" class=\"clear\" aria-label=\"清除搜索\" hidden>×</button></div>")
                .append("<select id=\"folderSelect\" class=\"folder-select\" aria-label=\"按笔记库筛选\">")
                .append(options).append("</select></div>\n")
                .append("<div class=\"resultbar\"><span id=\"resultCount\"></span>")
                .append("<button type=\"button\" id=\"sort\" class=\"sort\" aria-label=\"切换排序\">按最近修改</button></div>\n")
                .append("<section id=\"list\" class=\"note-list\" aria-live=\"polite\"></section>\n")
                .append("<div id=\"empty\" class=\"empty\" hidden>没有匹配的笔记<small>试试更短的关键词，或切回「全部").append(esc(label)).append("」</small></div>\n")
                .append("<button type=\"button\" id=\"more\" class=\"more\" hidden>显示更多</button>\n")
                .append("<noscript><div class=\"notice\">启用 JavaScript 后可按笔记库筛选和搜索；也可以直接在解压后的文件夹中打开每条笔记的 HTML。</div></noscript>\n")
                .append("</main>\n</div>\n")
                .append("<footer class=\"foot\">素笺 · 本地笔记库 · 所有页面离线可用</footer>\n")
                .append("<script id=\"data\" type=\"application/json\">").append(json).append("</script>\n")
                .append("<script>\n").append(indexJs()).append("</script>\n")
                .append("</body>\n</html>\n");
        return sb.toString();
    }

    // ---------------------------------------------------------------- helpers

    private static String pill(String text) { return pill(text, ""); }

    private static String pill(String text, String kind) {
        return "<span class=\"pill" + (kind.isEmpty() ? "" : " " + kind) + "\">" + esc(text) + "</span>";
    }

    private static String repeat(String s, int count) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < count; i++) sb.append(s);
        return sb.toString();
    }

    private static String folderGlyph() {
        return "<svg class=\"ficon\" viewBox=\"0 0 24 24\" aria-hidden=\"true\"><path d=\"M10 4H4c-1.1 0-2 .9-2 2v12c0 1.1.9 2 2 2h16c1.1 0 2-.9 2-2V8c0-1.1-.9-2-2-2h-8l-2-2z\"/></svg>";
    }

    private static String searchGlyph() {
        return "<svg class=\"sicon\" viewBox=\"0 0 24 24\" aria-hidden=\"true\"><path d=\"M15.5 14h-.79l-.28-.27A6.47 6.47 0 0 0 16 9.5 6.5 6.5 0 1 0 9.5 16c1.61 0 3.09-.59 4.23-1.57l.27.28v.79l5 4.99L20.49 19l-4.99-5zm-6 0C7.01 14 5 11.99 5 9.5S7.01 5 9.5 5 14 7.01 14 9.5 11.99 14 9.5 14z\"/></svg>";
    }

    static String esc(String value) {
        if (value == null) return "";
        StringBuilder sb = new StringBuilder(value.length() + 16);
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            switch (c) {
                case '&': sb.append("&amp;"); break;
                case '<': sb.append("&lt;"); break;
                case '>': sb.append("&gt;"); break;
                case '"': sb.append("&quot;"); break;
                case '\'': sb.append("&#39;"); break;
                default: sb.append(c);
            }
        }
        return sb.toString();
    }

    static String attr(String value) { return esc(value); }

    static String jsonString(String value) {
        if (value == null) return "";
        StringBuilder sb = new StringBuilder(value.length() + 16);
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            switch (c) {
                case '"': sb.append("\\\""); break;
                case '\\': sb.append("\\\\"); break;
                case '\n': sb.append("\\n"); break;
                case '\r': sb.append("\\r"); break;
                case '\t': sb.append("\\t"); break;
                case '<': sb.append("\\u003c"); break;
                case '>': sb.append("\\u003e"); break;
                case '&': sb.append("\\u0026"); break;
                case '\u2028': sb.append("\\u2028"); break;
                case '\u2029': sb.append("\\u2029"); break;
                default:
                    if (c < 0x20) sb.append(String.format("\\u%04x", (int) c));
                    else sb.append(c);
            }
        }
        return sb.toString();
    }

    // -------------------------------------------------------------------- CSS

    private static String varsCss() {
        return String.join("\n",
            ":root{--bg:#F3EADB;--card:#FFFBF4;--paper:#EFE4D1;--ink:#211B12;--muted:#5A5041;--line:#D9CDBB;--gold:#74570A;--gold-soft:#FFE4A8;--on-gold-soft:#2A1C00;--jade:#3E6B53;--jade-soft:#C5ECD0;--on-jade-soft:#0C2A1B;--danger:#B3261E;--danger-soft:#FFDAD6;--on-danger-soft:#410002}",
            "@media (prefers-color-scheme:dark){:root:not([data-theme=\"light\"]){--bg:#16120B;--card:#30291F;--paper:#241F17;--ink:#F0E6D7;--muted:#CCC0AD;--line:#4F4639;--gold:#EBC46F;--gold-soft:#5B4300;--on-gold-soft:#FFE1A0;--jade:#AAD0B3;--jade-soft:#2A4E38;--on-jade-soft:#C5ECD0;--danger:#FFB4AB;--danger-soft:#93000A;--on-danger-soft:#FFDAD6}}",
            ":root[data-theme=\"dark\"]{--bg:#16120B;--card:#30291F;--paper:#241F17;--ink:#F0E6D7;--muted:#CCC0AD;--line:#4F4639;--gold:#EBC46F;--gold-soft:#5B4300;--on-gold-soft:#FFE1A0;--jade:#AAD0B3;--jade-soft:#2A4E38;--on-jade-soft:#C5ECD0;--danger:#FFB4AB;--danger-soft:#93000A;--on-danger-soft:#FFDAD6}",
            "*{box-sizing:border-box}[hidden]{display:none!important}",
            "html{-webkit-text-size-adjust:100%;scroll-behavior:smooth}",
            "body{margin:0;background:var(--bg);color:var(--ink);font:16px/1.75 system-ui,-apple-system,\"Noto Sans SC\",\"PingFang SC\",\"Microsoft YaHei\",sans-serif;-webkit-font-smoothing:antialiased;text-rendering:optimizeLegibility}",
            "a{color:var(--gold);text-decoration-thickness:1px;text-underline-offset:3px}",
            "a:hover{text-decoration-thickness:2px}",
            "::selection{background:var(--gold-soft);color:var(--on-gold-soft)}",
            ":focus-visible{outline:2px solid var(--gold);outline-offset:2px}",
            ".brand{display:inline-flex;align-items:center;gap:8px;color:var(--ink);text-decoration:none;font-weight:700}",
            ".brand.static{cursor:default}",
            ".mark{display:grid;place-items:center;width:28px;height:28px;border-radius:8px;flex:none;background:linear-gradient(135deg,#FBE4A4,#EBC46F);color:#2F230A;font-family:\"Noto Serif CJK SC\",\"Noto Serif SC\",\"Songti SC\",serif;font-size:19px;font-weight:900;line-height:1;box-shadow:inset 0 0 0 1px rgba(90,60,10,.18)}",
            ".brand-name{font-family:\"Noto Serif CJK SC\",\"Noto Serif SC\",\"Songti SC\",serif;font-size:17px;letter-spacing:.06em}",
            "@media print{body{background:#fff!important;color:#111!important;font-size:11pt}.bar,.toolbar,.sidebar,.resultbar,.more,.hero-top,.notice,.foot{display:none!important}.sheet{max-width:none!important;margin:0!important;padding:0!important}.meta-head{border-color:#ccc}.note-body a{color:inherit}.note-body a[href^=\"http\"]::after{content:\" (\" attr(href) \")\";font-size:.82em;color:#555}pre,blockquote,table,img,figure{break-inside:avoid}h1,h2,h3,h4{break-after:avoid}}"
        );
    }

    private static String noteCss() {
        return String.join("\n",
            ".bar{max-width:820px;margin:0 auto;padding:16px 22px;display:flex;align-items:center;justify-content:space-between;gap:12px;color:var(--muted);font-size:13px}",
            ".back{color:var(--muted);text-decoration:none;padding:6px 10px;border-radius:999px;border:1px solid transparent}",
            ".back:hover{border-color:var(--line);color:var(--ink)}",
            ".sheet{max-width:820px;margin:0 auto 56px;padding:0 22px}",
            ".meta-head{padding:10px 0 22px;border-bottom:1px solid var(--line);margin-bottom:26px}",
            ".eyebrow{margin:0 0 8px;color:var(--gold);font-size:12px;font-weight:700;letter-spacing:.08em}",
            "h1{font-family:\"Noto Serif CJK SC\",\"Noto Serif SC\",\"Songti SC\",serif;font-size:clamp(28px,4.6vw,40px);line-height:1.32;letter-spacing:.01em;margin:0 0 14px;font-weight:700;overflow-wrap:anywhere}",
            ".chips{display:flex;flex-wrap:wrap;gap:6px;margin:0 0 12px}",
            ".tag{font-size:12px;padding:3px 10px;border-radius:999px;background:var(--gold-soft);color:var(--on-gold-soft);font-weight:600}",
            ".meta{display:flex;flex-wrap:wrap;gap:6px 22px;margin:0;color:var(--muted);font-size:12.5px}",
            ".meta>div{display:flex;gap:7px}.meta dt{color:var(--muted);opacity:.8}.meta dd{margin:0;font-variant-numeric:tabular-nums}",
            ".note-body{font-size:16.5px;line-height:1.88;overflow-wrap:anywhere}",
            ".note-body>:first-child{margin-top:0}",
            ".note-body>:last-child{margin-bottom:0}",
            ".note-body p{margin:0 0 1.08em}",
            ".note-body p.blank{margin:.32em 0;line-height:.78}",
            ".note-body h1,.note-body h2,.note-body h3,.note-body h4,.note-body h5,.note-body h6{font-family:\"Noto Serif CJK SC\",\"Noto Serif SC\",\"Songti SC\",serif;line-height:1.4;margin:1.8em 0 .65em;font-weight:700}",
            ".note-body h1{font-size:1.55em}.note-body h2{font-size:1.38em}.note-body h3{font-size:1.22em}.note-body h4{font-size:1.1em}.note-body h5,.note-body h6{font-size:1em;color:var(--ink)}",
            ".note-body a{overflow-wrap:anywhere}",
            ".note-body blockquote{margin:1.3em 0;padding:.15em 0 .15em 1em;border-left:3px solid var(--jade);color:var(--muted)}",
            ".note-body blockquote p:last-child{margin-bottom:0}",
            ".note-body code{font:0.9em/1.5 ui-monospace,SFMono-Regular,Menlo,Consolas,monospace;background:var(--paper);padding:.14em .38em;border-radius:5px}",
            ".note-body pre{margin:1.3em 0;padding:14px 16px;border:1px solid var(--line);border-radius:14px;background:var(--paper);overflow-x:auto;line-height:1.62;font-size:.92em}",
            ".note-body pre code{background:none;padding:0;border-radius:0;font-size:1em}",
            ".table-wrap{overflow-x:auto;margin:1.3em 0;border:1px solid var(--line);border-radius:14px}",
            ".note-body table{border-collapse:collapse;width:100%;font-size:.94em;line-height:1.55;margin:0}",
            ".note-body th,.note-body td{border-right:1px solid var(--line);border-bottom:1px solid var(--line);padding:8px 11px;text-align:left;vertical-align:top}",
            ".note-body th:last-child,.note-body td:last-child{border-right:0}.note-body tr:last-child td,.note-body tr:last-child th{border-bottom:0}",
            ".note-body th{background:var(--paper);font-weight:700}",
            ".note-body img{display:block;max-width:100%;height:auto;margin:1.1em auto;border-radius:14px}",
            ".note-body figure{margin:1.4em 0;text-align:center}.note-body figcaption{margin-top:6px;color:var(--muted);font-size:12px}",
            ".note-body hr{border:0;border-top:1px solid var(--line);margin:2.2em auto;width:42%}",
            ".note-body ul,.note-body ol{padding-left:1.55em;margin:1em 0}.note-body li{margin:.34em 0}",
            ".note-body ul.tasks{list-style:none;padding-left:0}",
            ".note-body li.task{position:relative;padding-left:1.75em;margin:.45em 0}",
            ".note-body li.task input{position:absolute;left:0;top:.38em;width:1.04em;height:1.04em;margin:0;accent-color:var(--jade)}",
            ".note-body li.task p{display:inline;margin:0}",
            ".note-body .card{margin:1em 0;padding:12px 14px;border:1px solid var(--line);border-radius:14px;background:var(--paper);font-size:.94em}",
            ".note-body span.card{display:inline-block;margin:0 2px;padding:2px 8px;border-radius:8px}",
            ".note-body .math{overflow-x:auto;padding:12px 14px;border-radius:12px;background:var(--paper);text-align:center}",
            ".note-body .missing{color:var(--muted);font-style:italic;text-align:center;padding:10px;border:1px dashed var(--line);border-radius:12px;background:var(--paper)}",
            ".note-body .ref{color:var(--jade);font-weight:600;text-decoration:none;border-bottom:1px dashed var(--jade)}",
            ".foot{margin-top:52px;padding-top:16px;border-top:1px solid var(--line);display:flex;justify-content:space-between;gap:12px;flex-wrap:wrap;color:var(--muted);font-size:12px}",
            "@media (max-width:560px){.bar{padding:12px 16px}.sheet{padding:0 16px}.note-body{font-size:16px;line-height:1.84}.meta{gap:4px 14px}}"
        );
    }

    private static String indexCss() {
        return String.join("\n",
            ".hero{max-width:1120px;margin:0 auto;padding:26px 22px 18px}",
            ".hero-top{display:flex;align-items:center;justify-content:space-between;gap:12px;margin-bottom:24px}",
            ".ghost{min-height:40px;padding:0 14px;border-radius:999px;border:1px solid var(--line);background:var(--card);color:var(--muted);font:inherit;font-size:12.5px;cursor:pointer}",
            ".ghost:hover{color:var(--ink);border-color:var(--gold)}",
            ".hero .eyebrow{margin:0 0 8px;color:var(--gold);font-size:12px;font-weight:700;letter-spacing:.08em}",
            ".hero h1{font-family:\"Noto Serif CJK SC\",\"Noto Serif SC\",\"Songti SC\",serif;font-size:clamp(34px,5vw,52px);line-height:1.15;letter-spacing:.01em;margin:0 0 8px;font-weight:700}",
            ".sub{margin:0;color:var(--muted);font-size:13.5px}",
            ".pills{display:flex;flex-wrap:wrap;gap:7px;margin-top:16px}",
            ".pill{font-size:12px;padding:4px 11px;border-radius:999px;background:var(--card);border:1px solid var(--line);color:var(--muted)}",
            ".pill.warn{background:var(--gold-soft);border-color:transparent;color:var(--on-gold-soft);font-weight:600}",
            ".notice{margin-top:14px;padding:10px 13px;border-radius:14px;background:var(--gold-soft);color:var(--on-gold-soft);font-size:13px}",
            ".layout{max-width:1120px;margin:0 auto;padding:4px 22px 48px;display:grid;grid-template-columns:248px minmax(0,1fr);gap:22px;align-items:start}",
            ".sidebar{position:sticky;top:16px;max-height:calc(100vh - 32px);overflow:auto;background:var(--card);border:1px solid var(--line);border-radius:20px;padding:10px}",
            ".side-title{margin:6px 10px 8px;font-size:11.5px;font-weight:700;letter-spacing:.08em;color:var(--muted)}",
            ".folder{display:flex;align-items:center;gap:8px;width:100%;min-height:40px;padding:7px 9px;padding-left:calc(9px + var(--d,0) * 15px);border:0;border-radius:12px;background:transparent;color:var(--ink);font:inherit;font-size:13.5px;text-align:left;cursor:pointer}",
            ".folder:hover{background:var(--paper)}",
            ".folder.active{background:var(--gold-soft);color:var(--on-gold-soft);font-weight:700}",
            ".ficon{width:16px;height:16px;flex:none;fill:currentColor;opacity:.55}",
            ".folder.active .ficon{opacity:.9}",
            ".fname{flex:1;min-width:0;overflow-wrap:anywhere}",
            ".fcount{font-size:11.5px;color:var(--muted);font-variant-numeric:tabular-nums}",
            ".folder.active .fcount{color:var(--on-gold-soft);opacity:.78}",
            ".content{min-width:0}",
            ".toolbar{display:flex;gap:10px;align-items:center}",
            ".search-wrap{position:relative;flex:1;min-width:0}",
            ".sicon{position:absolute;left:14px;top:50%;width:20px;height:20px;margin-top:-10px;fill:var(--muted);opacity:.75}",
            "#q{width:100%;height:48px;padding:0 46px 0 42px;border-radius:16px;border:1px solid var(--line);background:var(--card);color:var(--ink);font:inherit;font-size:14.5px;outline:none}",
            "#q:focus{border-color:var(--gold);box-shadow:0 0 0 2px var(--gold-soft)}",
            "#q::placeholder{color:var(--muted);opacity:.82}",
            "kbd{position:absolute;right:12px;top:50%;transform:translateY(-50%);padding:1px 6px;border:1px solid var(--line);border-radius:6px;background:var(--paper);color:var(--muted);font:11px/1.5 ui-monospace,monospace}",
            ".clear{position:absolute;right:8px;top:50%;transform:translateY(-50%);width:32px;height:32px;border:0;border-radius:999px;background:var(--paper);color:var(--muted);font-size:19px;line-height:1;cursor:pointer}",
            ".folder-select{display:none;height:48px;max-width:190px;padding:0 12px;border-radius:16px;border:1px solid var(--line);background:var(--card);color:var(--ink);font:inherit;font-size:13.5px}",
            ".resultbar{display:flex;align-items:center;justify-content:space-between;gap:12px;margin:12px 3px 8px;color:var(--muted);font-size:12.5px}",
            ".sort{border:0;background:transparent;color:var(--gold);font:inherit;font-size:12.5px;font-weight:600;padding:7px 9px;border-radius:999px;cursor:pointer}",
            ".sort:hover{background:var(--gold-soft);color:var(--on-gold-soft)}",
            ".note-list{display:grid;gap:8px}",
            ".note-card{display:flex;align-items:center;gap:12px;padding:12px 14px;border-radius:16px;border:1px solid var(--line);background:var(--card);color:var(--ink);text-decoration:none;transition:border-color .16s ease,transform .16s ease,background .16s ease}",
            ".note-card:hover{border-color:var(--gold);transform:translateY(-1px)}",
            ".note-card h2{margin:0;font-size:15px;font-weight:650;line-height:1.48;overflow-wrap:anywhere}",
            ".card-main{flex:1;min-width:0}",
            ".card-meta{display:flex;flex-wrap:wrap;gap:3px 11px;margin-top:4px;color:var(--muted);font-size:12px}",
            ".folder-tag{color:var(--gold);font-weight:650}",
            ".tags{color:var(--jade)}",
            ".arrow{color:var(--muted);font-size:18px;flex:none;transition:transform .16s ease,color .16s ease}",
            ".note-card:hover .arrow{transform:translateX(3px);color:var(--gold)}",
            ".more{display:block;margin:16px auto 0;min-height:44px;padding:0 22px;border-radius:999px;border:1px solid var(--line);background:var(--card);color:var(--gold);font:inherit;font-size:13.5px;font-weight:650;cursor:pointer}",
            ".more:hover{border-color:var(--gold)}",
            ".empty{margin-top:8px;padding:48px 20px;border:1px dashed var(--line);border-radius:18px;background:var(--card);text-align:center;color:var(--muted);font-size:14px}",
            ".empty small{display:block;margin-top:6px;opacity:.8;font-size:12px}",
            ".foot{max-width:1120px;margin:0 auto;padding:0 22px 34px;color:var(--muted);font-size:12px;text-align:center}",
            "@media (max-width:760px){.hero{padding:18px 16px 12px}.hero-top{margin-bottom:18px}.layout{grid-template-columns:1fr;padding:0 12px 32px;gap:10px}.sidebar{display:none}.folder-select{display:block;max-width:42%}.toolbar{gap:8px}.resultbar{margin-top:10px}.hero h1{font-size:34px}.foot{padding:0 16px 26px}}",
            "@media (max-width:430px){.toolbar{flex-wrap:wrap}.search-wrap{flex-basis:100%}.folder-select{max-width:none;width:100%}#q{font-size:14px}}",
            "@media (prefers-reduced-motion:reduce){html{scroll-behavior:auto}*{transition:none!important}}"
        );
    }

    // --------------------------------------------------------------------- JS

    private static String indexJs() {
        return String.join("\n",
            "(function(){",
            "'use strict';",
            "var data=JSON.parse(document.getElementById('data').textContent||'{\"notes\":[]}');",
            "var notes=data.notes||[];",
            "var state={folder:'',query:'',sort:'recent'};",
            "var filtered=[];var shown=0;var PAGE=60;",
            "var q=document.getElementById('q');",
            "var clearBtn=document.getElementById('clear');",
            "var list=document.getElementById('list');",
            "var more=document.getElementById('more');",
            "var empty=document.getElementById('empty');",
            "var countEl=document.getElementById('resultCount');",
            "var sortBtn=document.getElementById('sort');",
            "var select=document.getElementById('folderSelect');",
            "var sideButtons=[].slice.call(document.querySelectorAll('.sidebar .folder'));",
            "function norm(s){return (s||'').toLowerCase();}",
            "function inFolder(path,folder){return !folder||path===folder||path.indexOf(folder+'/')===0;}",
            "function matches(n,query){",
            "  if(!query)return true;",
            "  var hay=(n.t+' '+n.f+' '+(n.g||'')).toLowerCase();",
            "  var terms=query.split(/\\s+/);",
            "  for(var i=0;i<terms.length;i++)if(terms[i]&&hay.indexOf(terms[i])<0)return false;",
            "  return true;",
            "}",
            "function apply(){",
            "  var query=norm(state.query.trim());",
            "  filtered=notes.filter(function(n){return inFolder(n.f,state.folder)&&matches(n,query);});",
            "  if(state.sort==='title')filtered.sort(function(a,b){return a.t.localeCompare(b.t,'zh-CN');});",
            "  else filtered.sort(function(a,b){return (b.u||0)-(a.u||0);});",
            "  shown=0;list.textContent='';",
            "  if(!filtered.length){empty.hidden=false;more.hidden=true;countEl.textContent='0 条';return;}",
            "  empty.hidden=true;",
            "  countEl.textContent=(state.folder?'当前笔记库 · ':'')+filtered.length+' 条'+(query?'匹配':'笔记');",
            "  append();",
            "}",
            "function append(){",
            "  var end=Math.min(filtered.length,shown+PAGE);",
            "  var frag=document.createDocumentFragment();",
            "  for(var i=shown;i<end;i++){",
            "    var n=filtered[i];",
            "    var a=document.createElement('a');a.className='note-card';a.href=n.h||'#';",
            "    var main=document.createElement('div');main.className='card-main';",
            "    var h=document.createElement('h2');h.textContent=n.t||'无标题';main.appendChild(h);",
            "    var meta=document.createElement('div');meta.className='card-meta';",
            "    var f=document.createElement('span');f.className='folder-tag';f.textContent=n.f||'未分类';meta.appendChild(f);",
            "    if(n.s){var d=document.createElement('span');d.textContent=n.s;meta.appendChild(d);}",
            "    if(n.g){var g=document.createElement('span');g.className='tags';g.textContent=n.g;meta.appendChild(g);}",
            "    main.appendChild(meta);a.appendChild(main);",
            "    var arrow=document.createElement('span');arrow.className='arrow';arrow.setAttribute('aria-hidden','true');arrow.textContent='→';a.appendChild(arrow);",
            "    frag.appendChild(a);",
            "  }",
            "  list.appendChild(frag);shown=end;",
            "  more.hidden=shown>=filtered.length;",
            "  more.textContent='显示更多（还有 '+(filtered.length-shown)+' 条）';",
            "}",
            "function setFolder(path){",
            "  state.folder=path||'';",
            "  sideButtons.forEach(function(b){var on=(b.getAttribute('data-path')||'')===state.folder;b.classList.toggle('active',on);b.setAttribute('aria-pressed',on?'true':'false');});",
            "  if(select.value!==state.folder)select.value=state.folder;",
            "  apply();",
            "}",
            "function setQuery(value){",
            "  state.query=value||'';q.value=state.query;",
            "  clearBtn.hidden=!state.query;",
            "  kbdToggle();apply();",
            "}",
            "function kbdToggle(){var k=q.parentNode.querySelector('kbd');if(k)k.hidden=!!(state.query||document.activeElement===q);}",
            "sideButtons.forEach(function(b){b.addEventListener('click',function(){setFolder(b.getAttribute('data-path')||'');});});",
            "select.addEventListener('change',function(){setFolder(select.value);});",
            "var timer=null;",
            "q.addEventListener('input',function(){clearBtn.hidden=!q.value;if(timer)clearTimeout(timer);timer=setTimeout(function(){state.query=q.value;apply();},70);});",
            "q.addEventListener('focus',kbdToggle);q.addEventListener('blur',kbdToggle);",
            "clearBtn.addEventListener('click',function(){setQuery('');q.focus();});",
            "more.addEventListener('click',append);",
            "sortBtn.addEventListener('click',function(){state.sort=state.sort==='recent'?'title':'recent';sortBtn.textContent=state.sort==='recent'?'按最近修改':'按标题';apply();});",
            "document.addEventListener('keydown',function(e){",
            "  if(e.key==='/'&&document.activeElement!==q&&!/INPUT|TEXTAREA|SELECT/.test(document.activeElement.tagName)){e.preventDefault();q.focus();q.select();}",
            "  else if(e.key==='Escape'&&document.activeElement===q&&q.value){e.preventDefault();setQuery('');}",
            "});",
            "var root=document.documentElement;",
            "try{var saved=localStorage.getItem('sujian-theme');if(saved==='dark'||saved==='light')root.setAttribute('data-theme',saved);}catch(e){}",
            "document.getElementById('theme').addEventListener('click',function(){",
            "  var current=root.getAttribute('data-theme');",
            "  var prefers=window.matchMedia&&window.matchMedia('(prefers-color-scheme: dark)').matches;",
            "  var dark=current?current==='dark':prefers;",
            "  var next=dark?'light':'dark';root.setAttribute('data-theme',next);",
            "  try{localStorage.setItem('sujian-theme',next);}catch(e){}",
            "});",
            "apply();",
            "})();"
        );
    }
}
