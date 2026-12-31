package edu.spm.model.notice;

import java.util.List;

public final class NoticeDto {

    public record Publish(
        String title,
        String body,
        Boolean pinned
    ) {}

    public record Edit(
        Long id,
        String title,
        String body,
        Boolean pinned
    ) {}

    public record Pin(
        Long id,
        Boolean pinned
    ) {}

    public record Item(
        long id,
        long authorId,
        String title,
        String body,
        boolean pinned,
        String createdAt
    ) {}

    public record Page(
        List<Item> items,
        int page,
        int size,
        long total
    ) {}

    public record Created(long id) {}

    public record Result(boolean ok) {}
}