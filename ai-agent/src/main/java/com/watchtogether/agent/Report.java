package com.watchtogether.agent;

import com.watchtogether.agent.LogAnalyzer.Diagnosis;
import com.watchtogether.agent.ScenarioPlanner.Gap;
import com.watchtogether.agent.ScenarioResult.Violation;
import java.util.List;
import java.util.Set;

/** @param diagnosis null when nothing failed */
record Report(
        String model,
        boolean enoughCoverage,
        List<Gap> gaps,
        List<ScenarioResult> results,
        List<String> rejected,
        Set<String> uncovered,
        List<String> logErrors,
        Diagnosis diagnosis) {

    boolean defectsFound() {
        return !logErrors.isEmpty() || !results.stream().allMatch(ScenarioResult::passed);
    }

    private String verdict() {
        if (defectsFound()) {
            return "BAŞARISIZ, hata bulundu";
        }
        return enoughCoverage ? "BAŞARILI" : "SONUÇSUZ, yeterli gereksinim denenemedi";
    }

    String toMarkdown() {
        StringBuilder out = new StringBuilder();
        long failed = results.stream().filter(result -> !result.passed()).count();
        out.append("# AI Agent test raporu\n\n**Sonuç: ").append(verdict()).append("**\n\n")
                .append("%d senaryo çalıştırıldı, %d tanesi başarısız. Model: `%s`.\n\n"
                        .formatted(results.size(), failed, model))
                .append("Senaryoları dil modeli tasarladı. Başarılı/başarısız kararını dil modeli değil, ")
                .append("gereksinimleri kontrol eden kod verdi.\n\n");

        out.append("## Senaryolar\n\n| Senaryo | Üye | Adımlar | Denenen gereksinimler | Sonuç |\n|---|---|---|---|---|\n");
        for (ScenarioResult result : results) {
            out.append("| %s | %d | %s | %s | %s |\n".formatted(
                    cell(result.scenario().name()),
                    result.scenario().members(),
                    String.join("<br>", result.scenario().steps().stream().map(Scenario.Step::describe).toList()),
                    String.join(", ", result.exercised()),
                    result.passed() ? "geçti" : "**kaldı**"));
        }

        if (failed > 0) {
            out.append("\n## Bulunan hatalar\n\n");
            for (ScenarioResult result : results) {
                for (Violation violation : result.violations()) {
                    out.append("- **%s**, %s, adım %s: %s\n".formatted(violation.rule(),
                            cell(result.scenario().name()), violation.step(), cell(violation.detail())));
                }
            }
        }
        section(out, "Uygulama logundaki hatalar", logErrors);
        if (diagnosis != null) {
            out.append("\n## Olası neden (dil modelinin yorumu, doğrulanmadı)\n\n")
                    .append("- Neden: ").append(cell(diagnosis.probableCause())).append('\n')
                    .append("- Dayanak: ").append(cell(diagnosis.evidence())).append('\n')
                    .append("- Öneri: ").append(cell(diagnosis.suggestedFix())).append('\n');
        }

        section(out, "Mevcut testlerde eksik görülen durumlar (dil modelinin yorumu)",
                gaps.stream().map(gap -> gap.requirement() + ": " + gap.missingCase()).toList());
        section(out, "Bu çalıştırmada denenmeyen gereksinimler", List.copyOf(uncovered));
        section(out, "Geçersiz olduğu için çalıştırılmayan senaryolar", rejected);
        return out.toString();
    }

    private static void section(StringBuilder out, String title, List<String> lines) {
        if (!lines.isEmpty()) {
            out.append("\n## ").append(title).append("\n\n");
            lines.forEach(line -> out.append("- ").append(cell(line)).append('\n'));
        }
    }

    private static String cell(String text) {
        return text.replaceAll("\\s+", " ").replace("|", "\\|").replace("<", "&lt;");
    }
}
