/*
 * Copyright 2010 the original author or authors.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package org.gradle.api.internal.tasks.testing.retry;

import org.jspecify.annotations.Nullable;

import java.lang.annotation.Annotation;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

/**
 * Decides in a test worker how the tests of a test class are retried, based on the name and the annotations of the class.
 */
final class TestClassRetryInspector {
    private final ClassLoader testClassLoader;
    private final ClassNameGlobs includeClasses;
    private final ClassNameGlobs includeAnnotationClasses;
    private final ClassNameGlobs excludeClasses;
    private final ClassNameGlobs excludeAnnotationClasses;
    private final ClassNameGlobs classRetryIncludeClasses;
    private final ClassNameGlobs classRetryIncludeAnnotationClasses;

    TestClassRetryInspector(ClassLoader testClassLoader, TestRetryClassCriteria criteria) {
        this.testClassLoader = testClassLoader;
        this.includeClasses = new ClassNameGlobs(criteria.getIncludeClasses());
        this.includeAnnotationClasses = new ClassNameGlobs(criteria.getIncludeAnnotationClasses());
        this.excludeClasses = new ClassNameGlobs(criteria.getExcludeClasses());
        this.excludeAnnotationClasses = new ClassNameGlobs(criteria.getExcludeAnnotationClasses());
        this.classRetryIncludeClasses = new ClassNameGlobs(criteria.getClassRetryIncludeClasses());
        this.classRetryIncludeAnnotationClasses = new ClassNameGlobs(criteria.getClassRetryIncludeAnnotationClasses());
    }

    boolean isRetryable(String className) {
        if (!includeClasses.isEmpty() && !includeClasses.anyMatch(className)) {
            return false;
        }
        if (excludeClasses.anyMatch(className)) {
            return false;
        }
        if (includeAnnotationClasses.isEmpty() && excludeAnnotationClasses.isEmpty()) {
            return true;
        }
        Set<String> annotations = annotationsOf(className);
        if (!includeAnnotationClasses.isEmpty() && !includeAnnotationClasses.anyMatch(annotations)) {
            return false;
        }
        return !excludeAnnotationClasses.anyMatch(annotations);
    }

    boolean isRetriedAsWhole(String className) {
        if (classRetryIncludeClasses.anyMatch(className)) {
            return true;
        }
        if (classRetryIncludeAnnotationClasses.isEmpty()) {
            return false;
        }
        return classRetryIncludeAnnotationClasses.anyMatch(annotationsOf(className));
    }

    /**
     * The names of the annotations of the class, including the inherited annotations of its super classes.
     * Empty when the class cannot be loaded.
     */
    private Set<String> annotationsOf(String className) {
        Class<?> testClass = load(className);
        if (testClass == null) {
            return Collections.emptySet();
        }
        Set<String> names = new HashSet<String>();
        try {
            for (Annotation annotation : testClass.getAnnotations()) {
                names.add(annotation.annotationType().getName());
            }
        } catch (LinkageError | RuntimeException e) {
            // annotations that cannot be read are ignored
        }
        return names;
    }

    @Nullable
    private Class<?> load(String className) {
        try {
            // Do not initialize the class: its static initializer must only run when the test framework runs the class
            return Class.forName(className, false, testClassLoader);
        } catch (ClassNotFoundException | LinkageError e) {
            return null;
        }
    }
}
