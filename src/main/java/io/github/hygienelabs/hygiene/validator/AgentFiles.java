package io.github.hygienelabs.hygiene.validator;

import java.util.Set;
import java.util.regex.Pattern;

// the files that tell ai coding agents what to do, by path relative to the project root
final class AgentFiles {

    private static final Set<String> INSTRUCTIONS = Set.of(
            "AGENTS.md", "CLAUDE.md", "GEMINI.md", "QWEN.md", "WARP.md", "SKILL.md", "copilot-instructions.md",
            ".cursorrules", ".windsurfrules", ".clinerules");
    private static final Pattern INSTRUCTION_PATH = Pattern.compile("(?:.*/)?(?:"
            + "\\.(?:cursor|windsurf|claude|clinerules)/.*\\.mdc?"
            + "|\\.(?:aiassistant|amazonq|augment|continue|roo)/rules/.*\\.md"
            + "|\\.kiro/steering/.*\\.md"
            + "|\\.junie/guidelines\\.md"
            + "|\\.github/(?:instructions|prompts|agents)/.*\\.md)");

    private AgentFiles() {}

    static boolean isInstruction(String path) {
        return INSTRUCTIONS.contains(ValidatorFileUtils.fileName(path)) || INSTRUCTION_PATH.matcher(path).matches();
    }

    static boolean isMcpConfig(String path) {
        String name = ValidatorFileUtils.fileName(path);
        return name.equals(".mcp.json") || name.equals("mcp.json") || ("/" + path).endsWith("/.gemini/settings.json");
    }

    static boolean isClaudeSettings(String path) {
        return ("/" + path).endsWith("/.claude/settings.json") || ("/" + path).endsWith("/.claude/settings.local.json");
    }
}
