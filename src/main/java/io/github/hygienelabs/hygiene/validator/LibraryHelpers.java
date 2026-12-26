package io.github.hygienelabs.hygiene.validator;

import io.github.hygienelabs.hygiene.validator.NewHelpers.Helper;

import java.io.File;
import java.io.IOException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.net.URL;
import java.net.URLClassLoader;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.IntStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

// the public static methods of a library. its classes are only looked at, none of their code runs
final class LibraryHelpers {

    // nested classes, java 9 and newer variants, and packages that a library keeps to itself
    private static final Pattern NOT_FOR_USERS = Pattern.compile(
            ".*\\$.*|META-INF/.*|(?:.*/)?(?:internal|asm|cglib|objenesis|javapoet)/.*|(?:.*/)?(?:package|module)-info\\.class");

    private final List<Method> methods;

    private LibraryHelpers(List<Method> methods) {
        this.methods = methods;
    }

    // only methods with one of the names
    static LibraryHelpers read(File jar, Set<String> names) throws IOException {
        List<Method> methods = new ArrayList<>();
        try (ZipFile zip = new ZipFile(jar);
             URLClassLoader loader = new URLClassLoader(new URL[]{jar.toURI().toURL()}, ClassLoader.getPlatformClassLoader())) {
            for (ZipEntry entry : zip.stream().toList()) {
                String file = entry.getName();
                if (!file.endsWith(".class") || NOT_FOR_USERS.matcher(file).matches()) continue;
                for (Method method : publicMethods(loader, file.substring(0, file.length() - ".class".length()).replace('/', '.'))) {
                    if (names.contains(method.getName())) methods.add(method);
                }
            }
        }
        return new LibraryHelpers(methods);
    }

    // the ones that fit, those with the same types first
    List<Method> matching(Helper helper) {
        return methods.stream()
                .filter(method -> method.getName().equals(helper.name()) && fits(helper, method))
                .sorted(Comparator.comparingLong((Method method) -> differences(helper, method))
                        .thenComparing(method -> method.getDeclaringClass().getName()))
                .toList();
    }

    // could every call of the helper be a call of the method
    private static boolean fits(Helper helper, Method method) {
        Class<?>[] parameters = method.getParameterTypes();
        return parameters.length == helper.parameters().size()
                && IntStream.range(0, parameters.length).allMatch(i -> accepts(parameters[i], helper.parameters().get(i)))
                && (accepts(helper.returnType(), method.getReturnType()) || helper.returnType() == void.class && isExtra(method));
    }

    // the number of copied bytes, or the checked object itself. nobody misses them in a void method.
    // a text that comes back is the result, though
    private static boolean isExtra(Method method) {
        Class<?> type = method.getReturnType();
        return type == int.class || type == long.class || type == method.getParameterTypes()[0] && type != String.class;
    }

    // a method for any object rarely does the same as one for texts, even if the name is equal
    private static boolean accepts(Class<?> wanted, Class<?> given) {
        return wanted == given || wanted != Object.class && wanted.isAssignableFrom(given);
    }

    private static long differences(Helper helper, Method method) {
        Class<?>[] parameters = method.getParameterTypes();
        return IntStream.range(0, parameters.length).filter(i -> parameters[i] != helper.parameters().get(i)).count();
    }

    private static List<Method> publicMethods(ClassLoader loader, String name) {
        try {
            Class<?> type = Class.forName(name, false, loader);
            if (!Modifier.isPublic(type.getModifiers()) || type.isAnnotationPresent(Deprecated.class)) return List.of();
            return List.of(type.getDeclaredMethods()).stream()
                    .filter(method -> Modifier.isPublic(method.getModifiers()) && Modifier.isStatic(method.getModifiers()))
                    .filter(method -> !method.isSynthetic() && !method.isAnnotationPresent(Deprecated.class))
                    .toList();
        } catch (ClassNotFoundException | LinkageError e) {
            // needs an optional library that isn't there, or a newer java
            return List.of();
        }
    }
}
