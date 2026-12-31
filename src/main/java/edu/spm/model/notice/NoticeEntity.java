package edu.spm.model.notice;

import java.time.LocalDateTime;

public record NoticeEntity(
    long id,
    LocalDateTime createdAt,
    long courseId,
    long authorId,
    String title,
    String body,
    boolean pinned,
    String state
) {}