package org.perazimchurch.app.ai.local;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;
import org.junit.BeforeClass;
import org.junit.Test;
import org.perazimchurch.app.ai.library.KjvVerseText;

/** Measurement harness (2 Dec): runs the validator over the frozen fixture file and writes one row per case. Asserts nothing. */
public class QuotationFidelityMeasureTest {
    private static final Path FIXTURES = Paths.get("tools/ai-eval/ci-portability/validator");
    private static final Path REPORTS = Paths.get("build/reports/ai-eval/quotation-fidelity");
    private static KjvVerseText kjv;

    @BeforeClass
    public static void load() throws Exception {
        kjv = KjvVerseText.fromFiles(new File("src/main/assets/bible/text/KJV.tsv.gz"),
                new File("src/main/assets/bible/kjv_manifest.json"));
    }

    @Test
    public void measureFrozenFixtures() throws Exception {
        measure("measure-fixtures-v1.tsv", "measure-results-v1.tsv");
        measure("measure-fixtures-v2.tsv", "measure-results-v2.tsv");
        measure("measure-fixtures-v3.tsv", "measure-results-v3.tsv");
    }

    private static void measure(String fixtures, String results) throws Exception {
        List<String> lines = Files.readAllLines(FIXTURES.resolve(fixtures), StandardCharsets.UTF_8);
        StringBuilder out = new StringBuilder("id\tclass\texpect\toutcome\treason\tinput\tdisplayed\n");
        for (String line : lines.subList(1, lines.size())) {
            String[] f = line.split("\t", -1);
            QuotationFidelity.Verdict v = QuotationFidelity.verify(f[3], kjv);
            String outcome = !v.passed() ? "rejected" : v.notes.isEmpty() ? "accepted" : "unverified";
            String displayed = v.passed() ? (v.appendix().isEmpty() ? f[3] : f[3] + " " + v.appendix()) : "";
            out.append(f[0]).append('\t').append(f[1]).append('\t').append(f[2]).append('\t').append(outcome).append('\t')
                    .append(v.reason == null ? "" : v.reason).append('\t').append(f[3]).append('\t')
                    .append(displayed).append('\n');
        }
        Files.createDirectories(REPORTS);
        Files.write(REPORTS.resolve(results), out.toString().getBytes(StandardCharsets.UTF_8));
    }
}
