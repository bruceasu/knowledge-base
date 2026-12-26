package me.asu.kb.context;

import me.asu.kb.retrieval.KnowledgeRetriever;

/** Default deterministic coordinator behind the single public context-building seam. */
final class DefaultContextBuilder implements ContextBuilder {
  private final ContextCandidateResolver resolver;
  private final ContextCandidateOrganizer organizer = new ContextCandidateOrganizer();
  private final ContextBudgetPacker packer = new ContextBudgetPacker();

  DefaultContextBuilder(KnowledgeRetriever retriever, ContextRelationReader relationReader) {
    this.resolver =
        new ContextCandidateResolver(new ContextBuildCoordinator(retriever, relationReader));
  }

  @Override
  public EngineeringContext build(ContextRequest request) {
    var resolution = resolver.resolve(request);
    var organization = organizer.organize(resolution);
    return packer.pack(request, organization);
  }
}
