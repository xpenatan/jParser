package com.github.xpenatan.jparser.model;

import com.github.javaparser.JavaParser;
import com.github.javaparser.Position;
import com.github.javaparser.ast.CompilationUnit;
import com.github.xpenatan.jparser.model.Recipe.Block;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Pattern;

final class BaseBindingHeadings {
    private static final Pattern HEADER = Pattern.compile("\\[(-[A-Z_]+);(-[A-Z_]+)](.*)", Pattern.DOTALL);
    private static final Set<String> TARGETS = Set.of("JNI", "FFM", "TEAVM", "JNATIVE", "TEAVM_C");
    private static final Set<String> LANGUAGES = Set.of("C", "CPP", "JS", "FFM");
    private static final Set<String> COMMANDS = Set.of("NATIVE", "REPLACE", "REPLACE_BLOCK", "ADD", "ADD_RAW", "REMOVE");
    private static final Pattern INCLUDE_LINE = Pattern.compile("#\\h*include\\h*(" + Recipe.INCLUDE_OPERAND.pattern() + ")");
    private static final Pattern METHOD_INCLUDE = Pattern.compile("(?m)^\\h*#\\h*include\\b");

    private final String source;
    private final int[] lineStarts;
    private final char[] withoutComments;
    private final TreeMap<Integer, Block> blocks = new TreeMap<>();

    BaseBindingHeadings(JavaParser parser, CompilationUnit unit, String source, String text) {
        this.source = source;
        lineStarts = lineOffsets(text);
        withoutComments = text.toCharArray();
        for (var comment : unit.getAllContainedComments()) {
            var range = comment.getRange().orElseThrow();
            int end = offset(range.end) + 1;
            Arrays.fill(withoutComments, offset(range.begin), end, ' ');
            String content = comment.getContent().strip();
            if (comment.isBlockComment() && content.startsWith("[-")) {
                blocks.put(end, parseBlock(parser, content, range.begin.line));
            }
        }
    }

    List<Block> takeBefore(Position method) {
        return takeBefore(method, false);
    }

    List<Block> takeClassIncludes(Position declaration) {
        return takeBefore(declaration, true);
    }

    private List<Block> takeBefore(Position declaration, boolean includes) {
        int position = offset(declaration);
        var attached = new ArrayList<Block>();
        var entry = blocks.floorEntry(position);
        while (entry != null && new String(withoutComments, entry.getKey(), position - entry.getKey()).isBlank()) {
            if (entry.getValue().command().equals("INCLUDE") == includes) {
                attached.add(0, entry.getValue());
                blocks.remove(entry.getKey());
            }
            entry = blocks.lowerEntry(entry.getKey());
        }
        return attached;
    }

    void requireAllAttached() {
        if (!blocks.isEmpty()) {
            var block = blocks.firstEntry().getValue();
            throw error(block.line(), block.command().equals("INCLUDE")
                    ? "place -INCLUDE at the top of the class" : "binding has no following method");
        }
    }

    private Block parseBlock(JavaParser parser, String content, int line) {
        var match = HEADER.matcher(content);
        if (!match.matches()) {
            throw error(line, "invalid binding heading");
        }
        String target = match.group(1).substring(1);
        String command = match.group(2).substring(1);
        String body = match.group(3).stripIndent().strip();
        if (command.equals("INCLUDE") && (target.equals("C") || target.equals("CPP"))) {
            var headers = new ArrayList<String>();
            for (String directive : body.lines().map(String::strip).filter(s -> !s.isEmpty()).toList()) {
                var include = INCLUDE_LINE.matcher(directive);
                if (!include.matches()) throw error(line, "expected a literal #include in -" + target + ";-INCLUDE");
                headers.add(include.group(1));
            }
            if (headers.isEmpty()) throw error(line, "empty -" + target + ";-INCLUDE");
            return new Block(target, command, String.join("\n", headers), source, line);
        }
        if (command.equals("NATIVE") && target.equals("FFM") && body.startsWith("extern "))
            throw error(line, "FFM native blocks contain only the implementation body");
        if (command.equals("NATIVE") && TARGETS.contains(target) && !target.equals("FFM")) {
            throw error(line, "use -C, -CPP or -JS for a native body instead of -" + target);
        }
        if (!(command.equals("NATIVE") ? LANGUAGES.contains(target) : TARGETS.contains(target)) || !COMMANDS.contains(command)) {
            throw error(line, "unknown binding " + target + "/" + command);
        }
        if (command.equals("NATIVE") && !target.equals("JS") && METHOD_INCLUDE.matcher(body).find()) {
            throw error(line, "move #include to a [-" + target + ";-INCLUDE] block at the top of the class");
        }
        var parsed = switch (command) {
            case "ADD" -> parser.parse("class Helpers {\n" + body + "\n}");
            case "REPLACE" -> parser.parseMethodDeclaration(body);
            case "REPLACE_BLOCK" -> parser.parseBlock(body);
            default -> null;
        };
        if (parsed != null && !parsed.isSuccessful()) {
            throw error(line, "invalid " + target + "/" + command + " Java: " + parsed.getProblems());
        }
        return new Block(target, command, body, source, line);
    }

    private static int[] lineOffsets(String text) {
        int[] starts = new int[(int) text.chars().filter(c -> c == '\n').count() + 1];
        for (int i = 0, line = 0; i < text.length(); i++) {
            if (text.charAt(i) == '\n') {
                starts[++line] = i + 1;
            }
        }
        return starts;
    }

    private int offset(Position position) {
        return lineStarts[position.line - 1] + position.column - 1;
    }

    private IllegalArgumentException error(int line, String message) {
        return new IllegalArgumentException(source + ":" + line + ": " + message);
    }

}
