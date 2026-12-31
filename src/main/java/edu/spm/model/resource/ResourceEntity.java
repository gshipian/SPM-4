package edu.spm.model.resource;

public record ResourceEntity(
        long id,
        String createdAt,
        long courseId,
        long ownerId,
        String title,
        String category,
        String kind,
        String storageKey,
        String originalName,
        long bytes,
        boolean downloadable,
        String state) {
}
