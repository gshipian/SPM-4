package edu.spm.model.assessment;

import java.time.LocalDateTime;

public final class AssessmentEntity {
    public record Activity(long id, long teacherId, String kind, String title,
                           String description, LocalDateTime dueAt, String state) {}
    public record QuestionRow(long id, String prompt, String optionsJson, int correctIndex) {}
    public record SubmissionRow(long id, long studentId, long activityId, String content,
                                String answersJson, Integer score, String feedback, LocalDateTime submittedAt) {}
}
