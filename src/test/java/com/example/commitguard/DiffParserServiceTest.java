package com.example.commitguard;

import com.example.commitguard.config.AppProperties;
import com.example.commitguard.model.AppConfig;
import com.example.commitguard.model.DiffSummary;
import com.example.commitguard.model.FileDiff;
import com.example.commitguard.service.DiffParserService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.Collections;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Tests for {@link DiffParserService}.
 *
 * <p>Covers: standard paths, quoted paths with spaces, new/deleted/renamed files,
 * binary files, ignore globs, and line counting.
 */
class DiffParserServiceTest {

    private DiffParserService parser;
    private AppConfig testConfig;

    @BeforeEach
    void setUp() {
        AppProperties props = new AppProperties();
        props.getDiff().setMaxChars(50_000);
        parser = new DiffParserService(props);

        testConfig = AppConfig.builder()
                .ollamaUrl("http://localhost:11434")
                .model("test-model")
                .conventionalCommits(true)
                .ignoreFiles(Arrays.asList(
                        "*.lock",
                        "package-lock.json",
                        "pnpm-lock.yaml",
                        "yarn.lock",
                        "target/**",
                        "build/**",
                        "dist/**"
                ))
                .build();
    }

    // -----------------------------------------------------------------------
    // Empty / null input
    // -----------------------------------------------------------------------

    @Test
    @DisplayName("null diff returns empty summary")
    void testNullDiff() {
        DiffSummary summary = parser.parse(null, testConfig);
        assertNotNull(summary);
        assertTrue(summary.isEmpty());
        assertEquals(0, summary.getIncludedFileCount());
    }

    @Test
    @DisplayName("blank diff returns empty summary")
    void testBlankDiff() {
        DiffSummary summary = parser.parse("   ", testConfig);
        assertTrue(summary.isEmpty());
    }

    // -----------------------------------------------------------------------
    // Single file – standard path
    // -----------------------------------------------------------------------

    @Test
    @DisplayName("single modified file is parsed correctly")
    void testParseSingleModifiedFile() {
        String rawDiff =
                "diff --git a/src/main/java/example/App.java b/src/main/java/example/App.java\n"
                + "index abc..def 100644\n"
                + "--- a/src/main/java/example/App.java\n"
                + "+++ b/src/main/java/example/App.java\n"
                + "@@ -1,3 +1,4 @@\n"
                + " public class App {\n"
                + "-    private int val = 1;\n"
                + "+    private int val = 2;\n"
                + "+    // new comment\n"
                + " }\n";

        DiffSummary summary = parser.parse(rawDiff, testConfig);

        assertFalse(summary.isEmpty());
        assertEquals(1, summary.getIncludedFileCount());
        assertEquals(2, summary.getTotalAddedLines());
        assertEquals(1, summary.getTotalRemovedLines());

        FileDiff file = summary.getFiles().get(0);
        assertEquals("src/main/java/example/App.java", file.getFilePath());
        assertEquals("MODIFY", file.getChangeType());
        assertFalse(file.isBinary());
        assertFalse(file.isIgnored());
        assertTrue(file.getRawPatch().contains("+    private int val = 2;"));
    }

    // -----------------------------------------------------------------------
    // Multiple files
    // -----------------------------------------------------------------------

    @Test
    @DisplayName("multiple file diff produces correct file count and totals")
    void testParseMultipleFiles() {
        String rawDiff =
                "diff --git a/File1.java b/File1.java\n"
                + "--- a/File1.java\n"
                + "+++ b/File1.java\n"
                + "@@ -1,2 +1,2 @@\n"
                + "-one\n"
                + "+two\n"
                + "diff --git a/File2.java b/File2.java\n"
                + "--- a/File2.java\n"
                + "+++ b/File2.java\n"
                + "@@ -1,2 +1,3 @@\n"
                + "-old\n"
                + "+added1\n"
                + "+added2\n";

        DiffSummary summary = parser.parse(rawDiff, testConfig);
        assertEquals(2, summary.getFiles().size());
        assertEquals(2, summary.getIncludedFileCount());
        assertEquals(3, summary.getTotalAddedLines());
        assertEquals(2, summary.getTotalRemovedLines());
    }

    // -----------------------------------------------------------------------
    // New file (ADD)
    // -----------------------------------------------------------------------

    @Test
    @DisplayName("new file is detected as ADD")
    void testNewFile() {
        String rawDiff =
                "diff --git a/src/New.java b/src/New.java\n"
                + "new file mode 100644\n"
                + "--- /dev/null\n"
                + "+++ b/src/New.java\n"
                + "@@ -0,0 +1,3 @@\n"
                + "+public class New {}\n"
                + "+// hello\n"
                + "+// world\n";

        DiffSummary summary = parser.parse(rawDiff, testConfig);
        assertEquals(1, summary.getFiles().size());
        FileDiff file = summary.getFiles().get(0);
        assertEquals("src/New.java", file.getFilePath());
        assertEquals("ADD", file.getChangeType());
        assertEquals(3, file.getAddedLines());
        assertEquals(0, file.getRemovedLines());
    }

    // -----------------------------------------------------------------------
    // Deleted file (DELETE)
    // -----------------------------------------------------------------------

    @Test
    @DisplayName("deleted file is detected as DELETE")
    void testDeletedFile() {
        String rawDiff =
                "diff --git a/src/Old.java b/src/Old.java\n"
                + "deleted file mode 100644\n"
                + "--- a/src/Old.java\n"
                + "+++ /dev/null\n"
                + "@@ -1,2 +0,0 @@\n"
                + "-public class Old {}\n"
                + "-// gone\n";

        DiffSummary summary = parser.parse(rawDiff, testConfig);
        assertEquals(1, summary.getFiles().size());
        FileDiff file = summary.getFiles().get(0);
        // Path comes from the --- a/ line
        assertEquals("src/Old.java", file.getFilePath());
        assertEquals("DELETE", file.getChangeType());
    }

    // -----------------------------------------------------------------------
    // Renamed file (pure rename, no content changes)
    // -----------------------------------------------------------------------

    @Test
    @DisplayName("pure rename is detected as RENAME")
    void testPureRenameFile() {
        String rawDiff =
                "diff --git a/src/OldName.java b/src/NewName.java\n"
                + "similarity index 100%\n"
                + "rename from src/OldName.java\n"
                + "rename to src/NewName.java\n";

        DiffSummary summary = parser.parse(rawDiff, testConfig);
        assertEquals(1, summary.getFiles().size());
        FileDiff file = summary.getFiles().get(0);
        assertEquals("src/NewName.java", file.getFilePath());
        assertEquals("RENAME", file.getChangeType());
    }

    // -----------------------------------------------------------------------
    // Renamed AND modified file — must remain RENAME, not be downgraded to ADD
    // -----------------------------------------------------------------------

    @Test
    @DisplayName("renamed and modified file stays RENAME and content is captured")
    void testRenameWithModifications() {
        String rawDiff =
                "diff --git a/src/OldService.java b/src/NewService.java\n"
                + "similarity index 80%\n"
                + "rename from src/OldService.java\n"
                + "rename to src/NewService.java\n"
                + "--- a/src/OldService.java\n"
                + "+++ b/src/NewService.java\n"
                + "@@ -1,3 +1,4 @@\n"
                + " public class OldService {\n"
                + "-    // old comment\n"
                + "+    // new comment\n"
                + "+    void newMethod() {}\n"
                + " }\n";

        DiffSummary summary = parser.parse(rawDiff, testConfig);
        assertEquals(1, summary.getFiles().size());
        FileDiff file = summary.getFiles().get(0);
        assertEquals("src/NewService.java", file.getFilePath());
        // Must be RENAME, not ADD or MODIFY
        assertEquals("RENAME", file.getChangeType());
        // Content changes should still be counted
        assertTrue(file.getAddedLines() > 0);
    }

    // -----------------------------------------------------------------------
    // File path with spaces (Git-quoted path)
    // -----------------------------------------------------------------------

    @Test
    @DisplayName("file path containing spaces is parsed correctly")
    void testFilePathWithSpaces() {
        // Git wraps paths in double-quotes when they contain spaces
        String rawDiff =
                "diff --git \"a/src/My App Service.java\" \"b/src/My App Service.java\"\n"
                + "--- \"a/src/My App Service.java\"\n"
                + "+++ \"b/src/My App Service.java\"\n"
                + "@@ -1,2 +1,3 @@\n"
                + " class MyAppService {\n"
                + "+    // added\n"
                + " }\n";

        DiffSummary summary = parser.parse(rawDiff, testConfig);
        assertEquals(1, summary.getFiles().size());
        FileDiff file = summary.getFiles().get(0);
        assertEquals("src/My App Service.java", file.getFilePath());
        assertFalse(file.isBinary());
    }

    // -----------------------------------------------------------------------
    // Binary file
    // -----------------------------------------------------------------------

    @Test
    @DisplayName("binary file is detected as binary")
    void testBinaryFile() {
        String rawDiff =
                "diff --git a/resources/logo.png b/resources/logo.png\n"
                + "index abc..def 100644\n"
                + "Binary files a/resources/logo.png and b/resources/logo.png differ\n";

        DiffSummary summary = parser.parse(rawDiff, testConfig);
        assertEquals(1, summary.getFiles().size());
        FileDiff file = summary.getFiles().get(0);
        assertTrue(file.isBinary());
        assertEquals("resources/logo.png", file.getFilePath());
        // Binary files are included in the file list but don't contribute to added/removed counts
        assertEquals(0, summary.getTotalAddedLines());
    }

    // -----------------------------------------------------------------------
    // Ignore patterns
    // -----------------------------------------------------------------------

    @Test
    @DisplayName("lock file is ignored, non-lock file is included")
    void testIgnoreLockFile() {
        String rawDiff =
                "diff --git a/pom.xml b/pom.xml\n"
                + "--- a/pom.xml\n"
                + "+++ b/pom.xml\n"
                + "@@ -1,2 +1,2 @@\n"
                + "-old\n"
                + "+new\n"
                + "diff --git a/yarn.lock b/yarn.lock\n"
                + "--- a/yarn.lock\n"
                + "+++ b/yarn.lock\n"
                + "@@ -1,2 +1,2 @@\n"
                + "-old\n"
                + "+new\n";

        DiffSummary summary = parser.parse(rawDiff, testConfig);
        assertEquals(2, summary.getFiles().size());
        assertEquals(1, summary.getIncludedFileCount());
        assertEquals(1, summary.getIgnoredFileCount());

        FileDiff pomFile = summary.getFiles().get(0);
        assertFalse(pomFile.isIgnored());

        FileDiff lockFile = summary.getFiles().get(1);
        assertTrue(lockFile.isIgnored());
    }

    @Test
    @DisplayName("file inside target/ folder is ignored")
    void testIgnoreNestedTargetFile() {
        String rawDiff =
                "diff --git a/target/classes/com/App.class b/target/classes/com/App.class\n"
                + "--- a/target/classes/com/App.class\n"
                + "+++ b/target/classes/com/App.class\n"
                + "@@ -1,2 +1,2 @@\n"
                + "-old\n"
                + "+new\n"
                + "diff --git a/src/App.java b/src/App.java\n"
                + "--- a/src/App.java\n"
                + "+++ b/src/App.java\n"
                + "@@ -1,2 +1,2 @@\n"
                + "-old\n"
                + "+new\n";

        DiffSummary summary = parser.parse(rawDiff, testConfig);
        assertEquals(2, summary.getFiles().size());
        assertEquals(1, summary.getIgnoredFileCount());
        assertEquals(1, summary.getIncludedFileCount());

        FileDiff targetFile = summary.getFiles().get(0);
        assertTrue(targetFile.isIgnored());

        FileDiff srcFile = summary.getFiles().get(1);
        assertFalse(srcFile.isIgnored());
    }

    @Test
    @DisplayName("package-lock.json is ignored by exact name pattern")
    void testIgnorePackageLockJson() {
        String rawDiff =
                "diff --git a/package-lock.json b/package-lock.json\n"
                + "--- a/package-lock.json\n"
                + "+++ b/package-lock.json\n"
                + "@@ -1,2 +1,2 @@\n"
                + "-1\n"
                + "+2\n";

        DiffSummary summary = parser.parse(rawDiff, testConfig);
        assertEquals(1, summary.getFiles().size());
        assertTrue(summary.getFiles().get(0).isIgnored());
        assertTrue(summary.isEmpty());
    }

    // -----------------------------------------------------------------------
    // Added/removed line counting
    // -----------------------------------------------------------------------

    @Test
    @DisplayName("+++ and --- lines do not count as added or removed")
    void testLineCountingExcludesHeaders() {
        String rawDiff =
                "diff --git a/src/Count.java b/src/Count.java\n"
                + "--- a/src/Count.java\n"
                + "+++ b/src/Count.java\n"
                + "@@ -1,3 +1,4 @@\n"
                + " context line\n"
                + "-removed line\n"
                + "+added line 1\n"
                + "+added line 2\n"
                + " another context\n";

        DiffSummary summary = parser.parse(rawDiff, testConfig);
        assertEquals(2, summary.getTotalAddedLines());
        assertEquals(1, summary.getTotalRemovedLines());
    }

    // -----------------------------------------------------------------------
    // toCleanDiffText truncation
    // -----------------------------------------------------------------------

    @Test
    @DisplayName("toCleanDiffText truncates oversized diff")
    void testToCleanDiffTextTruncation() {
        AppProperties smallProps = new AppProperties();
        smallProps.getDiff().setMaxChars(50);
        DiffParserService smallParser = new DiffParserService(smallProps);

        FileDiff file = FileDiff.builder()
                .filePath("src/Big.java")
                .changeType("MODIFY")
                .rawPatch("@@ -1 +1 @@\n" + "+".repeat(200))
                .addedLines(1)
                .removedLines(0)
                .binary(false)
                .ignored(false)
                .build();

        DiffSummary summary = DiffSummary.builder()
                .files(Collections.singletonList(file))
                .totalAddedLines(1)
                .includedFileCount(1)
                .empty(false)
                .build();

        String result = smallParser.toCleanDiffText(summary);
        assertTrue(result.contains("TRUNCATED"));
        assertTrue(result.length() < 300); // much shorter than original
    }
}
