package com.dominiontrademarketing.kingdomcore.lessons;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;

/** Keeps docs/lessons.md honest: every file a guard names exists, and every row has a guard. */
class LessonsTest {
    private static final Path LESSONS = Path.of("docs/lessons.md");

    @Test
    void everyGuardFileExists() throws Exception {
        List<String> missing = new ArrayList<>();
        int rows = 0;
        for (String line : Files.readAllLines(LESSONS)) {
            if (!line.matches("\\| *\\d+ *\\|.*")) {
                continue;
            }
            rows++;
            String[] cells = line.split("\\|");
            String guard = cells[cells.length - 1].trim();
            assertTrue(guard.startsWith("Auto") || guard.startsWith("Review"),
                    "row needs an Auto or Review guard: " + line);
            Matcher m = Pattern.compile("`([^`]+)`").matcher(guard);
            while (m.find()) {
                String p = m.group(1);
                if (p.contains("/") && p.contains(".") && !Files.exists(Path.of(p))) {
                    missing.add(p);
                }
            }
        }
        assertTrue(rows >= 10, "lesson rows: " + rows);
        assertEquals(List.of(), missing, "guard files named in docs/lessons.md that don't exist");
    }

    @Test
    void claudeMdAndPrTemplatePointAtTheLessons() throws Exception {
        assertTrue(Files.readString(Path.of("CLAUDE.md")).contains("docs/lessons.md"));
        assertTrue(Files.readString(Path.of(".github/pull_request_template.md")).contains("docs/lessons.md"));
    }
}
