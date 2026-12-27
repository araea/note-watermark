package com.jy.notewatermark;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Desktop JVM checks for the exported reading page and offline library index. */
public final class ExportHtmlCheck {
    private static int failures;

    public static void main(String[] args) {
        eq("nested archive back-links", ExportHtml.indexHref("工作/项目A"), "../../index.html");
        eq("root back-link", ExportHtml.indexHref("开发"), "../index.html");
        eq("flat back-link", ExportHtml.indexHref(""), "index.html");
        eq("path encoding keeps slashes and encodes spaces", ExportHtml.encodePath("工作/项目 A/001_标题.html"),
                "%E5%B7%A5%E4%BD%9C/%E9%A1%B9%E7%9B%AE%20A/001_%E6%A0%87%E9%A2%98.html");

        Map<String, Integer> counts = new LinkedHashMap<String, Integer>();
        counts.put("工作/项目A", 2);
        counts.put("工作/项目B", 1);
        counts.put("未分类", 1);
        counts.put("空库", 0);
        counts.put("回收站", 3);
        List<ExportHtml.IndexFolder> folders = ExportHtml.folderTree(counts);
        List<String> tree = new ArrayList<String>();
        for (ExportHtml.IndexFolder f : folders) tree.add(f.depth + ":" + f.path + "=" + f.count);
        eq("folder tree aggregates child counts and parks special folders last", tree,
                Arrays.asList("0:工作=3", "1:工作/项目A=2", "1:工作/项目B=1", "0:未分类=1", "0:回收站=3"));

        List<ExportHtml.IndexEntry> entries = new ArrayList<ExportHtml.IndexEntry>();
        entries.add(new ExportHtml.IndexEntry("</script><script>alert(1)</script>", "工作/项目A",
                "工作/项目A/001.html", 1700000000000L, "2023-11-15 06:13", "标签A、标签B"));
        entries.add(new ExportHtml.IndexEntry("普通笔记", "未分类", "未分类/001_普通笔记.txt",
                1700000001000L, "2023-11-15 06:13", ""));
        String index = ExportHtml.archiveIndex("笔记", "2026-12-28 03:50", counts, entries, 2, 1, 4, false);
        check(index.contains("<!doctype html>") && index.contains("ColorOS 笔记"), "index is a complete page");
        check(index.contains("工作/项目A") && index.contains("data-path=\"工作/项目A\""),
                "index carries the nested folder paths");
        check(index.contains("<script id=\"data\" type=\"application/json\">")
                && index.contains("id=\"list\""), "index embeds its data and list inline");
        check(!index.contains("</script><script>alert(1)</script>"),
                "a note title cannot close the JSON script block");
        check(index.contains("\\u003c/script\\u003e\\u003cscript\\u003ealert(1)\\u003c/script\\u003e"),
                "the title is JSON-escaped instead");
        check(index.contains("已跳过 2 条加密") && index.contains("仅文本 1 条") && index.contains("附件 4"),
                "summary pills reflect skipped, plain-only and attachment counts");
        check(index.contains("id=\"folderSelect\"") && index.contains("id=\"q\"") && index.contains("id=\"theme\""),
                "index provides search, folder select and theme controls");
        check(!index.contains("http://") && !index.contains("https://"),
                "index never reaches the network");

        ExportHtml.Meta meta = new ExportHtml.Meta("标题 <x>", "笔记库", "工作/项目A",
                Arrays.asList("标签&1"), "2026-01-01 10:00", "2026-01-02 11:00");
        String page = ExportHtml.noteDocument(meta, "<p>正文</p>\n", "../../index.html");
        check(page.contains("<title>标题 &lt;x&gt; · 素笺</title>") && page.contains("标签&amp;1"),
                "note page escapes its title and tags");
        check(page.contains("工作 / 项目A") && page.contains("href=\"../../index.html\""),
                "note page shows the folder path and back-link");
        check(page.contains("prefers-color-scheme:dark") && page.contains("@media print"),
                "note page carries dark and print styles");
        check(page.contains("<article class=\"note-body\">\n<p>正文</p>"), "note body stays semantic HTML");

        if (failures > 0) {
            System.out.println(failures + " failed");
            System.exit(1);
        }
        System.out.println("all passed");
    }

    private static void check(boolean ok, String name) {
        System.out.println((ok ? "ok   " : "FAIL ") + name);
        if (!ok) failures++;
    }

    private static void eq(String name, Object actual, Object expected) {
        boolean same = actual == null ? expected == null : actual.equals(expected);
        check(same, name + (same ? "" : " (got " + actual + ", expected " + expected + ")"));
    }
}
