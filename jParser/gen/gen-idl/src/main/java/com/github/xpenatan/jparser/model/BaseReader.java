package com.github.xpenatan.jparser.model;

import com.github.javaparser.JavaParser;
import com.github.javaparser.ParserConfiguration;
import com.github.javaparser.ast.body.MethodDeclaration;
import com.github.javaparser.ast.body.TypeDeclaration;
import com.github.xpenatan.jparser.model.Recipe.Block;
import com.github.xpenatan.jparser.model.Recipe.Param;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

final class BaseReader {
    record Method(String owner, String name, String hook, NativeType result, List<Param> params,
                  List<Block> blocks, String source, int line, boolean exposed) {}

    record Bindings(List<Method> methods, List<Block> includes) {}

    private BaseReader() {
    }

    static Bindings read(Path root, Path directory) throws IOException {
        if (!Files.isDirectory(directory)) {
            return new Bindings(List.of(), List.of());
        }
        var configuration = new ParserConfiguration().setLanguageLevel(ParserConfiguration.LanguageLevel.JAVA_17);
        var parser = new JavaParser(configuration);
        var methods = new ArrayList<Method>();
        var includes = new ArrayList<Block>();
        try (var paths = Files.walk(directory)) {
            for (var file : paths.filter(p -> p.toString().endsWith(".java")).sorted().toList()) {
                String source = root.relativize(file).toString().replace('\\', '/');
                var bindings = readFile(parser, source, Files.readString(file).replace("\r\n", "\n"));
                methods.addAll(bindings.methods());
                includes.addAll(bindings.includes());
            }
        }
        return new Bindings(methods, includes);
    }

    private static Bindings readFile(JavaParser parser, String source, String text) {
        var result = parser.parse(text);
        if (!result.isSuccessful()) {
            throw new IllegalArgumentException(source + ": " + result.getProblems());
        }
        var unit = result.getResult().orElseThrow();
        var headings = new BaseBindingHeadings(parser, unit, source, text);
        var includes = new ArrayList<Block>();
        for (TypeDeclaration<?> type : unit.findAll(TypeDeclaration.class)) {
            includes.addAll(headings.takeClassIncludes(type.getBegin().orElseThrow()));
            var firstMember = type.getMembers().stream().findFirst();
            var start = firstMember.map(member -> member.getBegin().orElseThrow()).orElseGet(() -> type.getEnd().orElseThrow());
            includes.addAll(headings.takeClassIncludes(start));
        }
        var methods = new ArrayList<Method>();
        for (var method : unit.findAll(MethodDeclaration.class)) {
            var start = method.getBegin().orElseThrow();
            var blocks = headings.takeBefore(start);
            if (blocks.isEmpty() && !method.isStatic() && !method.isNative()) {
                continue;
            }
            method.getBody().ifPresent(body -> blocks.add(new Block("JAVA", "REPLACE_BLOCK", body.toString(), source, start.line)));
            var owner = method.findAncestor(TypeDeclaration.class).orElseThrow().getNameAsString();
            String hook = method.getNameAsString();
            var params = method.getParameters().stream()
                    .map(p -> new Param(p.getNameAsString(), NativeType.fromJava(p.getTypeAsString()))).toList();
            methods.add(new Method(owner, hook.replaceFirst("^internal_native_", ""), hook,
                    NativeType.fromJava(method.getTypeAsString()), params, List.copyOf(blocks), source, start.line, !method.isPrivate()));
        }
        headings.requireAllAttached();
        return new Bindings(methods, includes);
    }

}
