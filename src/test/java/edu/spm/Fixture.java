package edu.spm;
import edu.spm.model.Actor;
import edu.spm.service.Identity;
public final class Fixture implements Identity {
 public Actor active(long id){return switch((int)id){
 case 1->new Actor(1,"teacher","teacher","TEACHER");
 case 2->new Actor(2,"alice","alice","STUDENT");
 case 3->new Actor(3,"bob","bob","STUDENT");default->null;};}
 public static void main(String[] args){
  var f=new Fixture();edu.spm.common.Auth.teacher(f.active(1));
  if(f.active(4)!=null)throw new AssertionError();
  try{edu.spm.common.Auth.teacher(f.active(2));throw new AssertionError();}
  catch(edu.spm.exception.Problem e){if(e.status!=403)throw e;}
  System.out.println("身份替身与教师拒绝分支通过");
 }
}
