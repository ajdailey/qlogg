package io.github.ajdailey.qlogg.app.controller;

import java.util.ArrayList;
import java.util.List;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;

/** Records a class's log records as {@code LEVEL message} while open, INFO and above. */
final class CapturedLog extends Handler implements AutoCloseable {
  private final List<String> records = new ArrayList<String>();
  private final Logger logger;

  CapturedLog(Class<?> source) {
    logger = Logger.getLogger(source.getName());
    logger.addHandler(this);
    logger.setLevel(Level.INFO);
  }

  @Override
  public void publish(LogRecord record) {
    synchronized (records) {
      records.add(record.getLevel().getName() + " " + record.getMessage());
    }
  }

  @Override
  public void flush() {
    // Nothing is buffered.
  }

  /** Returns the records so far, oldest first. */
  List<String> records() {
    synchronized (records) {
      return new ArrayList<String>(records);
    }
  }

  @Override
  public void close() {
    logger.removeHandler(this);
    logger.setLevel(null);
  }
}
