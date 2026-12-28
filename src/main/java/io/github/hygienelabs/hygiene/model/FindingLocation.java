package io.github.hygienelabs.hygiene.model;

/**
 * Where a finding is: a file, and optionally the lines in it. The path is
 * relative to the module and uses forward slashes, such as
 * {@code src/main/java/App.java}. Lines start at 1; line 0 means the finding
 * is about the whole file.
 *
 * @param filePath the path relative to the module, with forward slashes
 * @param startLine the first line, starting at 1, or 0 for the whole file
 * @param endLine the last line, or 0 when {@code startLine} is 0
 */
public record FindingLocation(String filePath, int startLine, int endLine) {

    public FindingLocation {
        if (filePath == null || filePath.isBlank()) {
            throw new IllegalArgumentException("filePath must not be blank");
        }
        filePath = filePath.replace('\\', '/');
        if (startLine < 0) throw new IllegalArgumentException("startLine must be >= 0");
        // line 0 means the finding is about the whole file
        if (startLine == 0 && endLine != 0) {
            throw new IllegalArgumentException("endLine must be 0 when startLine is 0");
        }
        if (endLine < startLine) throw new IllegalArgumentException("endLine must be >= startLine");
    }

    /**
     * A finding about a whole file, without a line.
     *
     * @param filePath the path relative to the module, with forward slashes
     * @return the location
     */
    public static FindingLocation file(String filePath) {
        return new FindingLocation(filePath, 0, 0);
    }

    /**
     * A finding on one line of a file.
     *
     * @param filePath the path relative to the module, with forward slashes
     * @param line the line, starting at 1
     * @return the location
     */
    public static FindingLocation at(String filePath, int line) {
        return new FindingLocation(filePath, line, line);
    }

    /**
     * A finding covering several lines of a file.
     *
     * @param filePath the path relative to the module, with forward slashes
     * @param startLine the first line, starting at 1
     * @param endLine the last line, at least {@code startLine}
     * @return the location
     */
    public static FindingLocation range(String filePath, int startLine, int endLine) {
        return new FindingLocation(filePath, startLine, endLine);
    }

    /**
     * Whether this location names lines, instead of the whole file.
     *
     * @return {@code true} when there is a line to point at
     */
    public boolean hasRegion() {
        return startLine > 0;
    }
}
