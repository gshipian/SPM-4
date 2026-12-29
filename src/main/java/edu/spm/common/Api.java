package edu.spm.common;
import com.google.gson.*;
import jakarta.servlet.http.*;
import java.io.*;
public final class Api {
 private record Result(int code,String message,Object data){}
 public static final Gson JSON=new GsonBuilder().serializeNulls().create();
 public static void send(HttpServletResponse r,int status,String message,Object data)throws IOException{
  r.setStatus(status);r.setContentType("application/json;charset=UTF-8");
  r.getWriter().write(JSON.toJson(new Result(status<400?0:status*100+1,message,data)));
 }
}
