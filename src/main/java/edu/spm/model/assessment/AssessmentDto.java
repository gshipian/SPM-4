package edu.spm.model.assessment;

import java.math.BigDecimal;
import java.util.List;

public final class AssessmentDto {
    public record Draft(String prompt, List<String> options, int correctIndex) {}
    public record Plan(String title, String description, String dueAt, List<Draft> questions) {}
    public record Answer(long questionId, int index) {}
    public record Work(long activityId, String content, List<Answer> answers) {}
    public record Grade(long id, int score, String feedback) {}
    public record Question(long id, String prompt, List<String> options) {}
    public record KeyedQuestion(long id, String prompt, List<String> options, int correctIndex) {}
    public record Item(long id, String kind, String title, String description, String dueAt,
                       String state, List<?> questions) {}
    public record Submission(long id, long studentId, long activityId, String content,
                             List<Answer> answers, Integer score, String feedback, String submittedAt) {}
    public record Stats(long submitted, long graded, BigDecimal average) {}
    public record Page<T>(List<T> items, int page, int size, long total) {}
    public record Created(long id) {}
    public record Updated(boolean ok) {}
}
