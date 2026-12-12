package me.asu.kb.llm;

public interface LlmClient extends AutoCloseable {
  String generate(String prompt);

  @Override
  default void close() {}
}
