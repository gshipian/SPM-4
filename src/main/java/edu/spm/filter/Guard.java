package edu.spm.filter;
import edu.spm.common.*;
import edu.spm.service.account.AccountIdentity;
import edu.spm.exception.Problem;
import jakarta.servlet.*;
import jakarta.servlet.annotation.WebFilter;
import jakarta.servlet.http.*;
import java.io.*;
import java.util.Set;
@WebFilter("/api/v1/*")
public class Guard implements Filter {
 public void doFilter(ServletRequest req,ServletResponse res,FilterChain chain)throws IOException,ServletException{
  var q=(HttpServletRequest)req;var r=(HttpServletResponse)res;
  q.setCharacterEncoding("UTF-8");r.setHeader("X-Content-Type-Options","nosniff");r.setHeader("Cache-Control","no-store");
  try{
   String path=q.getRequestURI().substring(q.getContextPath().length());
   if(!q.getMethod().equals("GET")&&!"1".equals(q.getHeader("X-SPM")))throw new Problem(403,"缺少请求标记");
   if(!Set.of("/api/v1/health","/api/v1/account/login","/api/v1/account/register").contains(path)){
    var s=q.getSession(false);
    if(s==null||!(s.getAttribute("uid") instanceof Long id))throw new Problem(401,"请登录");
    var a=new AccountIdentity().active(id);
    if(a==null){s.invalidate();throw new Problem(401,"账号不可用");}
    q.setAttribute("actor",a);
   }
   chain.doFilter(q,r);
  }catch(Problem e){Api.send(r,e.status,e.getMessage(),null);}
   catch(com.google.gson.JsonParseException|NumberFormatException e){Api.send(r,400,"参数错误",null);}
   catch(Exception e){q.getServletContext().log("请求异常",e);if(!r.isCommitted())Api.send(r,500,"服务异常",null);}
 }
}
