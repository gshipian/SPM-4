package edu.spm.service.notice;

import edu.spm.common.Auth;
import edu.spm.dao.notice.NoticeDao;
import edu.spm.exception.Problem;
import edu.spm.model.Actor;
import edu.spm.model.notice.NoticeDto;
import edu.spm.model.notice.NoticeEntity;

import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;

public final class NoticeService {

    private final NoticeDao dao = new NoticeDao();

    private NoticeDto.Item toItem(NoticeEntity n) {
        return new NoticeDto.Item(
            n.id(),
            n.authorId(),
            n.title(),
            n.body(),
            n.pinned(),
            n.createdAt().toInstant(java.time.ZoneOffset.UTC).truncatedTo(java.time.temporal.ChronoUnit.SECONDS).toString()
        );
    }

    private void checkTeacher(Actor actor)
            throws SQLException {

        Auth.teacher(actor);

        if (!dao.isCourseTeacher(actor.id())) {
            throw new Problem(403, "没有课程管理权限");
        }
    }

    private void validate(String title, String body) {
        if (title == null || title.isBlank()
                || title.length() > 100) {
            throw new Problem(400, "公告标题不合法");
        }

        if (body == null || body.isBlank() || body.strip().length() > 5000) {
            throw new Problem(400, "公告内容不能为空");
        }
    }

    public NoticeDto.Page list(
            String keyword, int page, int size)
            throws SQLException {

        if (page < 1 || size < 1 || size > 50) {
            throw new Problem(400, "分页参数错误");
        }

        if (keyword != null && (keyword.isBlank() || keyword.length() > 50)) { throw new Problem(400, "搜索关键词不合法"); }

        String key = keyword == null
                ? "" : keyword.trim();

        List<NoticeDto.Item> items = new ArrayList<>();

        for (NoticeEntity n : dao.list(key, page, size)) {
            items.add(toItem(n));
        }

        return new NoticeDto.Page(
            items, page, size, dao.count(key)
        );
    }

    public NoticeDto.Item item(long id)
            throws SQLException {

        if (id <= 0) {
            throw new Problem(400, "公告编号错误");
        }

        NoticeEntity n = dao.find(id);

        if (n == null) {
            throw new Problem(404, "公告不存在");
        }

        return toItem(n);
    }

    public NoticeDto.Created publish(
            Actor actor, NoticeDto.Publish req)
            throws SQLException {

        checkTeacher(actor);

        if (req == null) {
            throw new Problem(400, "参数错误");
        }

        validate(req.title(), req.body());

        long id = dao.create(
            actor.id(),
            req.title().trim(),
            req.body().strip(),
            Boolean.TRUE.equals(req.pinned())
        );

        return new NoticeDto.Created(id);
    }
    public NoticeDto.Result edit(
            Actor actor, NoticeDto.Edit req)
            throws SQLException {

        checkTeacher(actor);

        if (req == null || req.id() == null
                || req.id() <= 0) {
            throw new Problem(400, "参数错误");
        }

        validate(req.title(), req.body());

        NoticeEntity n = dao.find(req.id());

        if (n == null) {
            throw new Problem(404, "公告不存在");
        }

        if (n.authorId() != actor.id()) {
            throw new Problem(403, "没有修改权限");
        }

        boolean pinned = req.pinned() == null
                ? n.pinned() : req.pinned();

        boolean ok = dao.update(
            req.id(),
            actor.id(),
            req.title().trim(),
            req.body().strip(),
            pinned
        );

        return new NoticeDto.Result(ok);
    }

    public NoticeDto.Result pin(
            Actor actor, NoticeDto.Pin req)
            throws SQLException {

        checkTeacher(actor);

        if (req == null || req.id() == null
                || req.id() <= 0
                || req.pinned() == null) {
            throw new Problem(400, "参数错误");
        }

        NoticeEntity n = dao.find(req.id());

        if (n == null) {
            throw new Problem(404, "公告不存在");
        }

        if (n.authorId() != actor.id()) {
            throw new Problem(403, "没有置顶权限");
        }

        boolean ok = dao.update(
            n.id(),
            actor.id(),
            n.title(),
            n.body(),
            req.pinned()
        );

        return new NoticeDto.Result(ok);
    }

    public NoticeDto.Result delete(
            Actor actor, long id)
            throws SQLException {

        checkTeacher(actor);

        if (id <= 0) {
            throw new Problem(400, "参数错误");
        }

        NoticeEntity n = dao.find(id);

        if (n == null) {
            throw new Problem(404, "公告不存在");
        }

        if (n.authorId() != actor.id()) {
            throw new Problem(403, "没有删除权限");
        }

        return new NoticeDto.Result(
            dao.delete(id, actor.id())
        );
    }
}