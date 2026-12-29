package edu.spm.common;
import edu.spm.exception.Problem;
import edu.spm.model.Actor;
import jakarta.servlet.http.*;
public final class Auth {
 public static void login(HttpServletRequest r,long id){
  var old=r.getSession(false);if(old!=null)old.invalidate();
  var s=r.getSession(true);s.setAttribute("uid",id);s.setMaxInactiveInterval(1800);
 }
 public static Actor actor(HttpServletRequest r){
  if(r.getAttribute("actor") instanceof Actor a)return a;
  throw new Problem(401,"请登录");
 }
 public static void teacher(Actor a){
  if(!"TEACHER".equals(a.role()))throw new Problem(403,"需要教师权限");
 }
}
