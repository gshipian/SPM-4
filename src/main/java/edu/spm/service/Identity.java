package edu.spm.service;
import edu.spm.model.Actor;
import java.sql.SQLException;
public interface Identity { Actor active(long id) throws SQLException; }
