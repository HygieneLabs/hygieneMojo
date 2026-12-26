package io.github.hygienelabs.hygiene.validator;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

// the static methods of a java file, as far as they work with types of the JDK only.
// a method with a type of the project can't be in a library
final class NewHelpers {

    private static final String NAME = "[A-Za-z_$][\\w$]*";
    private static final String GENERICS = "<[^(){};=]{0,300}>";
    private static final Pattern METHOD = Pattern.compile("\\bstatic\\s+(?:(?:final|synchronized|public|private|protected)\\s+)*"
            + "(?<variables>" + GENERICS + "\\s*)?"
            + "(?<type>[\\w.$]+(?:\\s*" + GENERICS + ")?(?:\\s*\\[\\s*])*)\\s+(?<name>" + NAME + ")"
            + "\\s*\\((?<parameters>[^(){};]*)\\)[^(){};=]*\\{");
    private static final Pattern PARAMETER = Pattern.compile("(?:final\\s+)?(?<type>.+?)\\s*\\b" + NAME + "\\s*(?<array>(?:\\[\\s*]\\s*)*)", Pattern.DOTALL);
    private static final Pattern ANNOTATION = Pattern.compile("@(?!interface\\b)[\\w.]+(?:\\s*\\([^()]*\\))?");
    private static final Pattern IMPORT = Pattern.compile("\\bimport\\s+([\\w.]+(?:\\.\\*)?)\\s*;");
    private static final Pattern INNER_GENERICS = Pattern.compile("<[^<>]*>");
    // possessive, a lazy loop overflows the stack in a long text block
    private static final Pattern COMMENT_OR_TEXT = Pattern.compile("/\\*.*?(?:\\*/|\\z)|//[^\n]*"
            + "|\"\"\"(?:\\\\.|\"(?!\"\")|[^\"\\\\])*+(?:\"\"\")?"
            + "|\"(?:\\\\.|[^\"\\\\\n])*+\"?"
            + "|'(?:\\\\.|[^'\\\\\n])*+'?", Pattern.DOTALL);
    private static final int MAX_DIMENSIONS = 3;
    // they say nothing without their class: a version isn't normalized like a path
    private static final Set<String> VAGUE = Set.of("main", "clone", "compare", "create", "equals", "get", "getMessage",
            "getName", "getPath", "getProperty", "hash", "hashCode", "isValid", "normalize", "parse", "toString", "valueOf");

    private static final Map<String, Class<?>> PRIMITIVES = List.<Class<?>>of(void.class, boolean.class, byte.class,
                    char.class, short.class, int.class, long.class, float.class, double.class).stream()
            .collect(Collectors.toUnmodifiableMap(Class::getName, type -> type));

    record Helper(String name, List<Class<?>> parameters, Class<?> returnType, int line, int lastLine) {

        String signature() {
            return NewHelpers.signature(name, parameters);
        }
    }

    private final String code;
    private final List<String> imports;
    private final List<Helper> helpers = new ArrayList<>();

    NewHelpers(String source) {
        code = blank(ANNOTATION, blank(COMMENT_OR_TEXT, source));
        imports = IMPORT.matcher(code).results().map(match -> match.group(1)).toList();
        for (Matcher method = METHOD.matcher(code); method.find(); ) {
            add(method);
        }
    }

    List<Helper> helpers() {
        return List.copyOf(helpers);
    }

    // a method that passes everything on to the library is no copy of it
    boolean calls(String type, String method) {
        String simpleName = type.substring(type.lastIndexOf('.') + 1);
        return imports.contains(type) && Pattern.compile("(?<![\\w.])" + call(simpleName, method)).matcher(code).find()
                || Pattern.compile(call(type, method)).matcher(code).find();
    }

    static String signature(String name, List<Class<?>> parameters) {
        return name + parameters.stream().map(Class::getSimpleName).collect(Collectors.joining(", ", "(", ")"));
    }

    private static String call(String type, String method) {
        return Pattern.quote(type) + "\\s*\\.\\s*" + Pattern.quote(method) + "\\s*\\(";
    }

    // spaces instead of the text, so that the line numbers stay
    private static String blank(Pattern what, String text) {
        return what.matcher(text).replaceAll(match -> match.group().replaceAll("[^\n]", " "));
    }

    private void add(Matcher method) {
        String name = method.group("name");
        Map<String, Class<?>> variables = variables(method.group("variables"));
        Class<?> returnType = type(method.group("type"), variables);
        List<Class<?>> parameters = parameters(method.group("parameters"), variables);
        // without a parameter only the name could be compared
        if (returnType == null || parameters.isEmpty() || VAGUE.contains(name)) return;
        helpers.add(new Helper(name, parameters, returnType, line(method.start("name")), line(method.end())));
    }

    // empty when there are none, or when one isn't from the JDK
    private List<Class<?>> parameters(String text, Map<String, Class<?>> variables) {
        List<Class<?>> types = new ArrayList<>();
        for (String part : withoutGenerics(text).split(",")) {
            Matcher parameter = PARAMETER.matcher(part.strip());
            Class<?> type = parameter.matches() ? type(parameter.group("type") + parameter.group("array"), variables) : null;
            if (type == null || type == void.class) return List.of();
            types.add(type);
        }
        return types;
    }

    // <T extends Comparable<T>> is a Comparable for the compiled method, and <T> an Object
    private Map<String, Class<?>> variables(String text) {
        Map<String, Class<?>> variables = new HashMap<>();
        if (text == null) return variables;
        String inside = text.strip();
        for (String part : withoutGenerics(inside.substring(1, inside.length() - 1)).split(",")) {
            String[] nameAndBound = part.strip().split("\\s+extends\\s+|\\s*&\\s*");
            variables.put(nameAndBound[0], nameAndBound.length == 1 ? Object.class : type(nameAndBound[1], variables));
        }
        return variables;
    }

    private Class<?> type(String text, Map<String, Class<?>> variables) {
        String type = withoutGenerics(text).replace("...", "[]").replaceAll("\\s", "");
        int array = type.indexOf('[');
        String name = array < 0 ? type : type.substring(0, array);
        int dimensions = array < 0 ? 0 : (type.length() - array) / 2;

        Class<?> found = variables.containsKey(name) ? variables.get(name) : PRIMITIVES.getOrDefault(name, jdkType(name));
        if (found == null || dimensions > MAX_DIMENSIONS || found == void.class && dimensions > 0) return null;
        for (int i = 0; i < dimensions; i++) found = found.arrayType();
        return found;
    }

    private Class<?> jdkType(String name) {
        if (name.contains(".")) return load(name);
        for (String imported : imports) {
            if (imported.endsWith("." + name)) return load(imported);
        }
        Class<?> found = load("java.lang." + name);
        for (String imported : imports) {
            if (found == null && imported.endsWith(".*")) found = load(imported.replace("*", name));
        }
        return found;
    }

    private static Class<?> load(String name) {
        if (!name.startsWith("java.")) return null;
        try {
            return Class.forName(name, false, ClassLoader.getPlatformClassLoader());
        } catch (ClassNotFoundException | LinkageError e) {
            return null;
        }
    }

    private static String withoutGenerics(String text) {
        String before;
        String after = text;
        do {
            before = after;
            after = INNER_GENERICS.matcher(before).replaceAll("");
        } while (!after.equals(before));
        return after;
    }

    private int line(int position) {
        return 1 + (int) code.substring(0, position).chars().filter(c -> c == '\n').count();
    }
}
