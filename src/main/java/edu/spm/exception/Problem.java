package edu.spm.exception;
public class Problem extends RuntimeException {
 public final int status;
 public Problem(int status,String publicMessage){super(publicMessage);this.status=status;}
}
