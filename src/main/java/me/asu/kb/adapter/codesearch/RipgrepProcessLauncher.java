package me.asu.kb.adapter.codesearch;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import me.asu.kb.adapter.ToolProcess;

/** Minimal Adapter-local process seam for controlled tests; it is not a general command runner. */
@FunctionalInterface
interface RipgrepProcessLauncher {
  ToolProcess start(List<String> arguments, Path workingDirectory) throws IOException;
}
