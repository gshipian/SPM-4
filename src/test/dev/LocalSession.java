package edu.spm;
import jakarta.servlet.annotation.WebServlet;
import jakarta.servlet.http.*;
import java.io.*;
@WebServlet("/local-session")
public class LocalSession extends HttpServlet {
 protected void doPost(HttpServletRequest q,HttpServletResponse r)throws IOException{
  if(!"127.0.0.1".equals(q.getRemoteAddr())||!"127.0.0.1".equals(q.getServerName())||!"1".equals(q.getHeader("X-SPM"))){r.sendError(403);return;}
  long id=Long.parseLong(q.getParameter("id"));if(id<1||id>3){r.sendError(400);return;}
  edu.spm.common.Auth.login(q,id);r.setStatus(204);
 }
}
