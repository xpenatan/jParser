package com.github.xpenatan.jparser.idl;

import com.github.xpenatan.jparser.idl.model.IdlAttribute;
import com.github.xpenatan.jparser.idl.model.IdlClass;
import com.github.xpenatan.jparser.idl.model.IdlConstructor;
import com.github.xpenatan.jparser.idl.model.IdlDeclaration;
import com.github.xpenatan.jparser.idl.model.IdlEnum;
import com.github.xpenatan.jparser.idl.model.IdlEnumValue;
import com.github.xpenatan.jparser.idl.model.IdlExtendedAttribute;
import com.github.xpenatan.jparser.idl.model.IdlFile;
import com.github.xpenatan.jparser.idl.model.IdlMember;
import com.github.xpenatan.jparser.idl.model.IdlMethod;
import com.github.xpenatan.jparser.idl.model.IdlParameter;
import com.github.xpenatan.jparser.idl.model.IdlSourceRange;
import com.github.xpenatan.jparser.idl.model.IdlType;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.regex.Pattern;

/** Reads the WebIDL dialect used by the Emscripten Binder and jParser's binding hints. */
public final class IdlParser {
    private static final Pattern TOKEN = Pattern.compile(
            "\\s+|//[^\\r\\n]*|/\\*[\\s\\S]*?\\*/|\"[^\"\\r\\n]*\"|[A-Za-z_][A-Za-z0-9_]*|[0-9]+|.");
    private static final Pattern IDENTIFIER = Pattern.compile("[A-Za-z_][A-Za-z0-9_]*");
    private static final Pattern RENAME = Pattern.compile("\\h*(?:,\\h*)?//\\h*\\[-RENAME=([A-Za-z_][A-Za-z_0-9]*)]");
    private static final Pattern NEW_OBJECT = Pattern.compile("\\h*//\\h*\\[-NEW_OBJECT]");
    private static final String HINT = "/* @jparser ";

    private record Token(String text, int start, int end, int line, boolean hint) {}

    private final String source;
    private final String text;
    private final List<Token> tokens = new ArrayList<>();
    private int index;

    private IdlParser(String source, String text) {
        this.source = source;
        this.text = text;
        int lastLine = tokenize(0, text.length(), 1);
        tokens.add(new Token("<end>", text.length(), text.length(), lastLine, false));
    }

    public static IdlFile parse(Path path) throws IOException {
        return parse(path.toString(), Files.readString(path));
    }

    public static IdlFile parse(String source, String text) {
        return new IdlParser(source, text).file();
    }

    private int tokenize(int start, int end, int line) {
        var matcher = TOKEN.matcher(text).region(start, end);
        while (matcher.find()) {
            String value = matcher.group();
            int nextLine = line + (int) value.chars().filter(c -> c == '\n').count();
            if (value.startsWith(HINT)) {
                tokens.add(new Token("[", matcher.start(), matcher.start() + HINT.length(), line, true));
                tokenize(matcher.start() + HINT.length(), matcher.end() - 2, line);
                tokens.add(new Token("]", matcher.end() - 2, matcher.end(), nextLine, true));
            } else if (!value.isBlank() && !value.startsWith("//") && !value.startsWith("/*")) {
                tokens.add(new Token(value, matcher.start(), matcher.end(), line, false));
            }
            line = nextLine;
        }
        return line;
    }

    private IdlFile file() {
        var declarations = new ArrayList<IdlDeclaration>();
        var bases = new LinkedHashMap<String, String>();
        var origins = new LinkedHashMap<String, Token>();
        var binder = new StringBuilder(text);
        var inheritance = new StringBuilder();
        while (!peek("<end>")) {
            Token start = current();
            var attributes = extendedAttributes();
            if (attributes.isEmpty() && index + 1 < tokens.size() && tokens.get(index + 1).text().equals("implements")) {
                String child = identifier();
                expect("implements");
                String base = identifier();
                if (bases.putIfAbsent(child, base) != null) throw error("Conflicting parents for " + child);
                origins.put(child, start);
                expect(";");
            } else if (take("enum")) {
                declarations.add(enumeration(start, attributes));
            } else {
                if (peek("callback")) throw error("Emscripten WebIDL Binder needs a JSImplementation interface for a callback");
                expect("interface");
                String name = identifier();
                if (peek(":")) {
                    Token colon = current();
                    expect(":");
                    String base = identifier();
                    if (bases.putIfAbsent(name, base) != null) throw error("Conflicting parents for " + name);
                    origins.put(name, colon);
                    // Keep source offsets intact when rewriting colon inheritance as an implements declaration.
                    for (int i = colon.start(); i < tokens.get(index - 1).end(); i++) {
                        if (binder.charAt(i) != '\n') binder.setCharAt(i, ' ');
                    }
                    inheritance.append("\n").append(name).append(" implements ").append(base).append(";\n");
                }
                expect("{");
                var members = new ArrayList<IdlMember>();
                while (!take("}")) members.add(member(name));
                expect(";");
                declarations.add(new IdlClass(name, range(start), attributes, members));
            }
        }
        var names = new HashSet<String>();
        for (var declaration : declarations) if (declaration instanceof IdlClass) names.add(declaration.name());
        for (var child : bases.keySet()) {
            String where = source + ":" + origins.get(child).line() + ": ";
            if (!names.contains(child)) throw new IllegalArgumentException(where + "Unknown derived interface " + child);
            if (!names.contains(bases.get(child))) throw new IllegalArgumentException(where + "Unknown base " + bases.get(child));
            var visited = new HashSet<String>();
            for (String type = child; type != null; type = bases.get(type)) {
                if (!visited.add(type)) throw new IllegalArgumentException(where + "Inheritance cycle at " + type);
            }
        }
        return new IdlFile(source, text, declarations, bases, binder.append(inheritance).toString());
    }

    private IdlEnum enumeration(Token start, List<IdlExtendedAttribute> attributes) {
        String name = identifier();
        var values = new ArrayList<IdlEnumValue>();
        var names = new HashSet<String>();
        expect("{");
        do {
            Token token = current();
            String javaName = null;
            for (var hint : extendedAttributes()) {
                if (!hint.hint() || !hint.name().equals("JavaName") || hint.value() == null || javaName != null)
                    throw error("Expected one JavaName hint on enum member");
                javaName = hint.value();
            }
            String spelling = string();
            for (String part : spelling.split("::", -1)) {
                if (!IDENTIFIER.matcher(part).matches()) throw error("Invalid enum member " + spelling);
            }
            var value = new IdlEnumValue(spelling, range(token), trailingName(javaName));
            if (!names.add(value.name())) throw error("Duplicate enum member " + value.name());
            values.add(value);
        } while (take(",") && !peek("}"));
        expect("}");
        expect(";");
        return new IdlEnum(name, range(start), attributes, values);
    }

    private String trailingName(String existing) {
        Token last = tokens.get(index - 1);
        var match = RENAME.matcher(text).region(last.end(), text.length());
        if (!match.lookingAt()) return existing;
        if (existing != null) throw new IllegalArgumentException(source + ":" + last.line() + ": Duplicate Java name");
        return match.group(1);
    }

    private IdlMember member(String owner) {
        Token start = current();
        var attributes = extendedAttributes();
        boolean isStatic = take("static");
        boolean readOnly = take("readonly");
        if (take("attribute")) {
            var type = type();
            String name = identifier();
            expect(";");
            return new IdlAttribute(name, range(start), attributes, isStatic, type, readOnly);
        }
        if (readOnly) throw error("readonly requires an attribute");
        if (peek("constructor")) throw error("Use a named Binder constructor: void " + owner + "(...)");
        var result = type();
        String name = identifier();
        var parameters = parameters();
        expect(";");
        String alias = trailingName(null);
        if (alias != null) {
            if (attributes.stream().anyMatch(a -> a.name().equals("JavaName"))) throw error("Duplicate Java name");
            attributes.add(new IdlExtendedAttribute("JavaName", alias, true));
        }
        if (NEW_OBJECT.matcher(text).region(tokens.get(index - 1).end(), text.length()).lookingAt())
            attributes.add(new IdlExtendedAttribute("OwnedFactory", null, true));
        if (result.name().equals("void") && !result.array() && !result.nullable() && name.equals(owner)) {
            if (isStatic) throw error("Invalid owned constructor on " + owner);
            return new IdlConstructor(name, range(start), attributes, parameters);
        }
        return new IdlMethod(name, range(start), attributes, isStatic, result, parameters);
    }

    private List<IdlParameter> parameters() {
        expect("(");
        var result = new ArrayList<IdlParameter>();
        if (!peek(")")) {
            boolean optionalSeen = false;
            do {
                Token start = current();
                var attributes = extendedAttributes();
                boolean optional = take("optional");
                if (!optional && optionalSeen) throw error("Required parameter follows an optional parameter");
                optionalSeen |= optional;
                var type = type();
                String name = identifier();
                String initial = null;
                if (take("=")) {
                    if (!optional) throw error("A default requires an optional parameter");
                    int offset = current().start();
                    if (current().text().startsWith("\"")) string();
                    else if (!(take("true") || take("false") || take("null"))) {
                        take("-");
                        if (!current().text().matches("[0-9]+")) throw error("Expected a WebIDL default value");
                        index++;
                        if (take(".")) {
                            if (!current().text().matches("[0-9]+")) throw error("Expected decimal digits");
                            index++;
                        }
                    }
                    initial = text.substring(offset, tokens.get(index - 1).end());
                }
                result.add(new IdlParameter(name, range(start), attributes, type, optional, initial));
            } while (take(","));
        }
        expect(")");
        return result;
    }

    private IdlType type() {
        String name = take("unsigned") ? "unsigned " + identifier() : identifier();
        if ((name.equals("long") || name.equals("unsigned long")) && take("long")) name += " long";
        boolean array = take("[");
        if (array) expect("]");
        return new IdlType(name, array, take("?"));
    }

    private List<IdlExtendedAttribute> extendedAttributes() {
        var attributes = new ArrayList<IdlExtendedAttribute>();
        while (peek("[")) {
            boolean hint = current().hint();
            expect("[");
            do {
                String name = identifier();
                String value = null;
                if (take("=")) {
                    if (current().text().startsWith("\"")) value = string();
                    else {
                        if (!current().text().matches("[0-9]+")) throw error("Expected a quoted value or a nonnegative integer");
                        value = current().text();
                        index++;
                    }
                }
                attributes.add(new IdlExtendedAttribute(name, value, hint));
            } while (take(","));
            expect("]");
        }
        return attributes;
    }

    private String string() {
        String value = current().text();
        if (value.length() < 2 || !value.startsWith("\"") || !value.endsWith("\"")) throw error("Expected a quoted string");
        index++;
        return value.substring(1, value.length() - 1);
    }

    private String identifier() {
        String value = current().text();
        if (!IDENTIFIER.matcher(value).matches()) throw error("Expected a name, found " + value);
        index++;
        return value;
    }

    private IdlSourceRange range(Token start) {
        Token last = tokens.get(index - 1);
        return new IdlSourceRange(start.start(), last.end(), start.line(), last.line());
    }

    private Token current() { return tokens.get(index); }
    private boolean peek(String value) { return current().text().equals(value); }
    private boolean take(String value) {
        if (!peek(value)) return false;
        index++;
        return true;
    }
    private void expect(String value) {
        if (!take(value)) throw error("Expected '" + value + "', found " + current().text());
    }
    private IllegalArgumentException error(String message) {
        return new IllegalArgumentException(source + ":" + current().line() + ": " + message);
    }
}
