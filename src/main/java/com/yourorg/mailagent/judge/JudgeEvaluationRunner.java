package com.yourorg.mailagent.judge;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * 离线评测运行器，§10.1 + §10.2。
 * 加载 CSV 评测数据集，对分类和回复任务进行评估，输出 Accuracy/平均分。
 * 用法：java -cp mail-agent.jar com.yourorg.mailagent.judge.JudgeEvaluationRunner dataset.csv
 */
public class JudgeEvaluationRunner {

    private static final Logger log = LoggerFactory.getLogger(JudgeEvaluationRunner.class);

    public static void main(String[] args) throws Exception {
        if (args.length < 1) {
            System.out.println("Usage: JudgeEvaluationRunner <dataset.csv>");
            System.exit(1);
        }

        Path csvPath = Path.of(args[0]);
        if (!Files.exists(csvPath)) {
            System.err.println("Dataset not found: " + csvPath);
            System.exit(2);
        }

        List<EvaluationRecord> records = loadDataset(csvPath);
        if (records.isEmpty()) {
            System.err.println("No records found in dataset");
            System.exit(3);
        }

        // §10.1：分类评估
        evaluateClassification(records);

        // §10.2：回复质量评估
        evaluateReply(records);
    }

    /** §10.1：分类 Accuracy >= 95%。 */
    private static void evaluateClassification(List<EvaluationRecord> records) {
        int total = records.size();
        int correct = 0;

        for (EvaluationRecord r : records) {
            if (r.expectedCategory != null && r.expectedCategory.equalsIgnoreCase(r.predictedCategory)) {
                correct++;
            }
        }

        double accuracy = (double) correct / total * 100;
        System.out.printf("=== Classification Evaluation (§10.1) ===%n");
        System.out.printf("Total: %d, Correct: %d, Accuracy: %.2f%%%n", total, correct, accuracy);
        System.out.printf("Threshold: >= 95%% — %s%n%n",
                accuracy >= 95.0 ? "PASS" : "FAIL (CI/CD must block deployment)");
    }

    /** §10.2：回复质量 >= 4.2/5。 */
    private static void evaluateReply(List<EvaluationRecord> records) {
        var scored = records.stream()
                .filter(r -> r.replyScore > 0)
                .toList();

        if (scored.isEmpty()) {
            System.out.println("=== Reply Evaluation (§10.2) ===\nNo scored replies found.");
            return;
        }

        double avgScore = scored.stream().mapToDouble(r -> r.replyScore).average().orElse(0);
        System.out.printf("=== Reply Quality Evaluation (§10.2) ===%n");
        System.out.printf("Scored replies: %d, Average score: %.2f/5%n", scored.size(), avgScore);
        System.out.printf("Threshold: >= 4.2/5 — %s%n%n",
                avgScore >= 4.2 ? "PASS" : "FAIL (CI/CD must block deployment)");
    }

    private static List<EvaluationRecord> loadDataset(Path path) throws Exception {
        List<EvaluationRecord> records = new ArrayList<>();
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(
                Files.newInputStream(path)))) {
            String header = reader.readLine(); // skip header
            String line;
            while ((line = reader.readLine()) != null) {
                String[] cols = line.split(",");
                if (cols.length >= 4) {
                    EvaluationRecord r = new EvaluationRecord();
                    r.expectedCategory = cols[0].trim();
                    r.emailSubject = cols[1].trim();
                    r.emailBody = cols[2].trim();
                    r.predictedCategory = cols[3].trim();
                    if (cols.length >= 5 && !cols[4].isBlank()) {
                        try {
                            r.replyScore = Double.parseDouble(cols[4].trim());
                        } catch (NumberFormatException ignored) {}
                    }
                    records.add(r);
                }
            }
        }
        return records;
    }

    static class EvaluationRecord {
        String expectedCategory;
        String emailSubject;
        String emailBody;
        String predictedCategory;
        double replyScore;
    }
}
