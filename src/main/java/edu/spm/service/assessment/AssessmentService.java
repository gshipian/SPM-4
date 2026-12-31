package edu.spm.service.assessment;

import edu.spm.common.Api;
import edu.spm.common.Auth;
import edu.spm.dao.assessment.AssessmentDao;
import edu.spm.exception.Problem;
import edu.spm.model.Actor;
import edu.spm.model.assessment.AssessmentDto.*;
import edu.spm.model.assessment.AssessmentEntity.*;
import java.sql.SQLException;
import java.time.*;
import java.util.*;
import static edu.spm.dao.assessment.AssessmentDao.transaction;

public final class AssessmentService {
    private static final Updated OK = new Updated(true);

    private static void require(boolean valid) {
        if (!valid) throw new Problem(400, "请检查输入内容及范围");
    }

    private static void student(Actor actor) {
        if (!"STUDENT".equals(actor.role())) throw new Problem(403, "仅限学生操作");
    }

    private static boolean teacher(AssessmentDao dao, Actor actor) throws SQLException {
        if ("STUDENT".equals(actor.role())) return false;
        Auth.teacher(actor);
        if (!dao.teaches(actor.id())) throw new Problem(403, "仅限本课教师");
        return true;
    }

    private static Activity find(AssessmentDao dao, long id, boolean lock) throws SQLException {
        Activity a = dao.activity(id, lock);
        if (a == null) throw new Problem(404, "活动不存在");
        return a;
    }

    private static Activity own(AssessmentDao dao, Actor actor, long id, boolean lock) throws SQLException {
        Auth.teacher(actor);
        Activity a = find(dao, id, lock);
        if (!teacher(dao, actor) || a.teacherId() != actor.id()) throw new Problem(403, "无权管理该活动");
        return a;
    }

    private static boolean open(Activity a) {
        return "OPEN".equals(a.state()) && a.dueAt().isAfter(LocalDateTime.now(ZoneOffset.UTC));
    }

    private static void checkOpen(Activity a) {
        if (!open(a)) throw new Problem(409, "活动已截止");
    }

    private static String iso(LocalDateTime time) {
        return time.toInstant(ZoneOffset.UTC).toString();
    }

    private static void kind(String k) {
        require("HOMEWORK".equals(k) || "QUIZ".equals(k));
    }

    private static String text(String s, int max) {
        String value = s.strip();
        require(!value.isEmpty() && value.codePointCount(0, value.length()) <= max);
        return value;
    }

    private static LocalDateTime deadline(String value) {
        require(value.matches("[0-9]{4}-[0-9]{2}-[0-9]{2}T[0-9]{2}:[0-9]{2}:[0-9]{2}Z"));
        try {
            var due = LocalDateTime.parse(value.substring(0, 19));
            if (!due.isAfter(LocalDateTime.now(ZoneOffset.UTC))) throw new Problem(400, "截止时间必须晚于现在");
            return due;
        } catch (DateTimeException e) { throw new Problem(400, "截止时间格式错误"); }
    }

    public static List<Draft> validateQuestions(String type, List<Draft> drafts) {
        kind(type);
        require(type.equals("HOMEWORK") ? drafts.isEmpty() : drafts.size() >= 1 && drafts.size() <= 20);
        List<Draft> result = new ArrayList<>();
        for (Draft q : drafts) {
            int n = q.options().size();
            require(n >= 2 && n <= 6 && q.correctIndex() >= 0 && q.correctIndex() < n);
            var options = q.options().stream().map(o -> text(o, 100)).toList();
            require(new HashSet<>(options).size() == n);
            result.add(new Draft(text(q.prompt(), 500), options, q.correctIndex()));
        }
        return result;
    }

    private void saveQuestions(AssessmentDao dao, long id, List<Draft> questions) throws SQLException {
        for (Draft q : questions)
            dao.addQuestion(id, q.prompt(), Api.JSON.toJson(q.options()), q.correctIndex());
    }

    public Created publish(Actor actor, String type, Plan p) throws SQLException {
        Auth.teacher(actor);
        var questions = validateQuestions(type, p.questions());
        return transaction(d -> {
            teacher(d, actor);
            long id = d.publish(actor.id(), type, text(p.title(), 100), text(p.description(), 5000), deadline(p.dueAt()));
            saveQuestions(d, id, questions);
            return new Created(id);
        });
    }

    public Updated edit(Actor actor, long id, Plan p) throws SQLException {
        Auth.teacher(actor);
        return transaction(d -> {
            Activity a = own(d, actor, id, true);
            checkOpen(a);
            if (d.hasWork(id)) throw new Problem(409, "已有提交，无法编辑");
            var questions = validateQuestions(a.kind(), p.questions());
            d.edit(id, actor.id(), text(p.title(), 100), text(p.description(), 5000), deadline(p.dueAt()));
            saveQuestions(d, id, questions);
            return OK;
        });
    }

    private static List<String> options(QuestionRow q) {
        return List.of(Api.JSON.fromJson(q.optionsJson(), String[].class));
    }

    private Item view(AssessmentDao dao, Activity a, boolean keys) throws SQLException {
        List<Object> questions = new ArrayList<>();
        for (var q : dao.questions(a.id())) {
            questions.add(keys ? new KeyedQuestion(q.id(), q.prompt(), options(q), q.correctIndex())
                               : new Question(q.id(), q.prompt(), options(q)));
        }
        return new Item(a.id(), a.kind(), a.title(), a.description(), iso(a.dueAt()),
            open(a) ? "OPEN" : "CLOSED", questions);
    }

    public Item item(Actor actor, long id) throws SQLException {
        return transaction(d -> view(d, find(d, id, false), teacher(d, actor)));
    }

    public Page<Item> list(Actor actor, String type, int page, int size) throws SQLException {
        if (type != null) kind(type);
        return transaction(d -> {
            boolean keys = teacher(d, actor);
            List<Item> items = new ArrayList<>();
            for (Activity a : d.list(type, size, (page - 1L) * size)) items.add(view(d, a, keys));
            return new Page<>(items, page, size, d.count(type));
        });
    }

    public static int score(List<QuestionRow> questions, List<Answer> answers) {
        require(!questions.isEmpty() && questions.size() == answers.size());
        Map<Long,Integer> choices = new HashMap<>();
        for (Answer a : answers) require(choices.put(a.questionId(), a.index()) == null);
        int correct = 0;
        for (QuestionRow q : questions) {
            Integer index = choices.get(q.id());
            require(index != null && index >= 0 && index < options(q).size());
            if (index == q.correctIndex()) correct++;
        }
        return (int) Math.round(100.0 * correct / questions.size());
    }

    public Created submit(Actor actor, Work w) throws SQLException {
        student(actor);
        try {
            return transaction(d -> {
                Activity a = find(d, w.activityId(), true);
                checkOpen(a);
                if (d.mine(a.id(), actor.id(), true) != null) throw new Problem(409, "请勿重复提交");
                Integer grade = null;
                String body = w.content().strip();
                if ("HOMEWORK".equals(a.kind())) {
                    require(w.answers().isEmpty());
                    body = text(body, 5000);
                } else {
                    require(body.isEmpty());
                    grade = score(d.questions(a.id()), w.answers());
                }
                return new Created(d.submit(a.id(), actor.id(), body, Api.JSON.toJson(w.answers()), grade));
            });
        } catch (SQLException e) {
            if (e.getErrorCode() == 1062) throw new Problem(409, "请勿重复提交");
            throw e;
        }
    }

    public Updated revise(Actor actor, long id, String content) throws SQLException {
        student(actor);
        return transaction(d -> {
            Activity a = find(d, id, true);
            checkOpen(a);
            if (!"HOMEWORK".equals(a.kind())) throw new Problem(409, "测试不可修改");
            var row = d.mine(id, actor.id(), true);
            if (row == null) throw new Problem(404, "未提交作业");
            if (row.score() != null) throw new Problem(409, "已评分，无法修改");
            d.revise(id, actor.id(), text(content, 5000));
            return OK;
        });
    }

    private Submission result(SubmissionRow row) {
        if (row == null) throw new Problem(404, "暂无提交");
        return new Submission(row.id(), row.studentId(), row.activityId(), row.content(),
            List.of(Api.JSON.fromJson(row.answersJson(), Answer[].class)),
            row.score(), row.feedback(), iso(row.submittedAt()));
    }

    public Submission mine(Actor actor, long id) throws SQLException {
        student(actor);
        return transaction(d -> result(d.mine(find(d, id, false).id(), actor.id(), false)));
    }

    public Updated grade(Actor actor, Grade g) throws SQLException {
        Auth.teacher(actor);
        require(g.score() >= 0 && g.score() <= 100);
        String feedback = text(g.feedback(), 500);
        return transaction(d -> {
            Long id = d.activityOf(g.id());
            if (id == null) throw new Problem(404, "找不到提交记录");
            if (!"HOMEWORK".equals(own(d, actor, id, true).kind())) throw new Problem(409, "测试由系统评分");
            d.grade(g.id(), id, g.score(), feedback);
            return OK;
        });
    }

    public Page<Submission> submissions(Actor actor, long id, int page, int size) throws SQLException {
        Auth.teacher(actor);
        return transaction(d -> {
            own(d, actor, id, false);
            var items = d.submissions(id, size, (page - 1L) * size).stream().map(this::result).toList();
            return new Page<>(items, page, size, d.stats(id).submitted());
        });
    }

    public Stats stats(Actor actor, long id) throws SQLException {
        Auth.teacher(actor);
        return transaction(d -> {
            own(d, actor, id, false);
            return d.stats(id);
        });
    }
}
