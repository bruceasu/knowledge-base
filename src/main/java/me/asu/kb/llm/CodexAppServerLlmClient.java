package me.asu.kb.llm;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/** One authenticated local Codex process and one ephemeral thread per prompt. */
public final class CodexAppServerLlmClient implements LlmClient {
  private final Path executable;
  private final String model;

  public CodexAppServerLlmClient(String executable, String model) {
    if (executable == null || !Path.of(executable).isAbsolute()) {
      throw new IllegalArgumentException("codex_executable must be an absolute path");
    }
    this.executable = Path.of(executable).normalize();
    this.model = model;
  }

  @Override
  public String generate(String prompt) {
    Path directory = null;
    Process process = null;
    try {
      directory = Files.createTempDirectory("kb-codex-");
      var builder = new ProcessBuilder(executable.toString(), "app-server", "--listen", "stdio://")
          .directory(directory.toFile()).redirectError(ProcessBuilder.Redirect.DISCARD);
      builder.environment().keySet().removeIf(name -> name.startsWith("KB_")
          || name.equals("DEEPSEEK_API_KEY") || name.equals("OPENAI_API_KEY"));
      Process server = process = builder.start();
      var session = new CodexAppServerSession(server.inputReader(StandardCharsets.UTF_8),
          server.outputWriter(StandardCharsets.UTF_8));
      var result = new FutureTask<>(() -> session.generate(model, prompt));
      var worker = new Thread(result, "kb-codex-stdio");
      worker.setDaemon(true);
      worker.start();
      return result.get(60, TimeUnit.SECONDS);
    } catch (InterruptedException interrupted) {
      Thread.currentThread().interrupt();
      throw new IllegalStateException("Codex app-server interrupted");
    } catch (TimeoutException timeout) {
      throw new IllegalStateException("Codex app-server timed out");
    } catch (IOException | ExecutionException failure) {
      throw new IllegalStateException("Codex app-server did not complete the request");
    } finally {
      if (process != null) {
        process.descendants().forEach(ProcessHandle::destroyForcibly);
        process.destroyForcibly();
      }
      if (directory != null) {
        try {
          Files.deleteIfExists(directory);
        } catch (IOException notEmpty) {
          directory.toFile().deleteOnExit();
        }
      }
    }
  }
}
