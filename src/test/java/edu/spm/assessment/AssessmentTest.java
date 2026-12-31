package edu.spm.assessment;

import edu.spm.common.Api;
import edu.spm.exception.Problem;
import edu.spm.model.Actor;
import edu.spm.model.assessment.AssessmentDto.*;
import edu.spm.model.assessment.AssessmentEntity.QuestionRow;
import edu.spm.service.assessment.AssessmentService;
import java.util.*;
import static edu.spm.service.assessment.AssessmentService.*;

public class AssessmentTest {
    interface Action { void run() throws Exception; }
    static int passed;
    static void check(boolean ok) {
        if (!ok) throw new AssertionError("case " + (passed + 1));
        passed++;
    }
    static void reject(int status, Action action) throws Exception {
        try { action.run(); } catch (Problem p) { check(p.status == status); return; }
        throw new AssertionError("expected " + status);
    }
    public static void main(String[] args) throws Exception {
        var draft = new Draft(" 单选 ", List.of("A", "B"), 1);
        check(validateQuestions("QUIZ", Collections.nCopies(20,draft)).size() == 20);
        reject(400, () -> validateQuestions("QUIZ", Collections.nCopies(21,draft)));
        reject(400, () -> validateQuestions("HOMEWORK", List.of(draft)));
        reject(400, () -> validateQuestions("QUIZ", List.of()));
        reject(400, () -> validateQuestions("QUIZ", List.of(new Draft("题",List.of("B"," B "),0))));
        reject(400, () -> validateQuestions("QUIZ", List.of(new Draft("题",List.of("A","B"),2))));
        var rows = new ArrayList<QuestionRow>();
        for (int i=1; i<=3; i++) rows.add(new QuestionRow(i,"题",Api.JSON.toJson(draft.options()),1));
        var a = new Answer(1,1);
        var b = new Answer(2,1);
        var c = new Answer(3,0);
        check(score(rows,List.of(c,b,a)) == 67);
        check(score(rows,List.of(c,new Answer(2,0),a)) == 33);
        reject(400, () -> score(rows,List.of(a,b)));
        reject(400, () -> score(rows,List.of(a,b,a)));
        reject(400, () -> score(rows,List.of(a,b,new Answer(4,1))));
        reject(400, () -> score(rows,List.of(a,b,new Answer(3,2))));
        check(!Api.JSON.toJson(new Question(1,"?",draft.options())).contains("correctIndex"));
        var s = new AssessmentService();
        var alice = new Actor(2,"alice","alice","STUDENT");
        var teacher = new Actor(1,"teacher","teacher","TEACHER");
        reject(403, () -> s.grade(alice,new Grade(1,90,"好")));
        reject(403, () -> s.mine(teacher,1));
        reject(400, () -> s.grade(teacher,new Grade(1,101,"好")));
        System.out.println("AssessmentTest PASS " + passed);
    }
}
