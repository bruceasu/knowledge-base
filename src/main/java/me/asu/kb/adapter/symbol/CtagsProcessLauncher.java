package me.asu.kb.adapter.symbol;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import me.asu.kb.adapter.ToolProcess;

/** Package-private process seam for deterministic Adapter tests. */
interface CtagsProcessLauncher {
  ToolProcess start(List<String> arguments, Path workingDirectory) throws IOException;
}
