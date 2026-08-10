package com.acme.frostfixture;

public final class ReflectionLookup {
    private ReflectionLookup() {
    }

    public static String verifyNames() {
        try {
            Class<?> target = Class.forName("com.acme.frostfixture.ReflectionTarget");
            Object instance = target.getConstructor(String.class).newInstance("reflection");
            var method = target.getDeclaredMethod("hiddenMethod");
            method.setAccessible(true);
            return (String) method.invoke(instance);
        } catch (ReflectiveOperationException exception) {
            throw new IllegalStateException("reflection fixture failed", exception);
        }
    }
}
