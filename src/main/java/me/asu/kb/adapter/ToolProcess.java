package me.asu.kb.adapter;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.TimeUnit;

/** Process lifecycle shared by the ripgrep and Ctags adapters. */
public interface ToolProcess {
  InputStream standardOutput();

  boolean waitFor(Duration timeout) throws InterruptedException;

  int exitCode();

  void destroy();

  void destroyForcibly();

  static ToolProcess start(
      List<String> arguments, Path directory, long minimumWaitMillis) throws IOException {
    Process process = new ProcessBuilder(arguments)
        .directory(directory.toFile())
        .redirectError(ProcessBuilder.Redirect.DISCARD)
        .start();
    return new ToolProcess() {
      @Override
      public InputStream standardOutput() {
        return process.getInputStream();
      }

      @Override
      public boolean waitFor(Duration timeout) throws InterruptedException {
        return process.waitFor(Math.max(minimumWaitMillis, timeout.toMillis()), TimeUnit.MILLISECONDS);
      }

      @Override
      public int exitCode() {
        return process.exitValue();
      }

      @Override
      public void destroy() {
        process.destroy();
      }

      @Override
      public void destroyForcibly() {
        process.destroyForcibly();
      }
    };
  }

  static void terminate(ToolProcess process, Duration grace) {
    process.destroy();
    try {
      if (!process.waitFor(grace)) {
        process.destroyForcibly();
        process.waitFor(grace);
      }
    } catch (InterruptedException error) {
      Thread.currentThread().interrupt();
      process.destroyForcibly();
    }
  }
}
