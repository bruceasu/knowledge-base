package me.asu.kb.llm;

/** Keep local import, search and deterministic summaries usable without credentials. */
public final class DisabledLlmClient implements LlmClient {
  @Override
  public String generate(String prompt) {
    return "";
  }
}
