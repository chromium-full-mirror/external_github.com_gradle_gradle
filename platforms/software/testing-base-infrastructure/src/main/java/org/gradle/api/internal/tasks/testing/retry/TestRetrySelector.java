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

import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * Tells the build process how a failed test is selected when it is retried, when the test framework knows more than the name of the test.
 *
 * <p>Attached to the failure of a test by a test worker.
 * It is consumed by the test retry in the build process and is not a result of the test.</p>
 */
public final class TestRetrySelector {
    @Nullable
    private final String selectorClassName;
    @Nullable
    private final String uniqueId;
    @Nullable
    private final String methodName;
    private final Set<String> relatedMethodNames;

    private TestRetrySelector(@Nullable String selectorClassName, @Nullable String uniqueId, @Nullable String methodName, Set<String> relatedMethodNames) {
        this.selectorClassName = selectorClassName;
        this.uniqueId = uniqueId;
        this.methodName = methodName;
        this.relatedMethodNames = Collections.unmodifiableSet(new LinkedHashSet<String>(relatedMethodNames));
    }

    /**
     * Exactly the failed test runs again, selected by its unique identifier for the test framework.
     *
     * @param selectorClassName the name of the test class that is the root of the test, which is the class that a test worker processes when it runs the test
     */
    public static TestRetrySelector uniqueId(String selectorClassName, String uniqueId) {
        return new TestRetrySelector(selectorClassName, uniqueId, null, Collections.<String>emptySet());
    }

    /**
     * All tests of the class of the failed test run again.
     */
    public static TestRetrySelector wholeClass() {
        return new TestRetrySelector(null, null, null, Collections.<String>emptySet());
    }

    /**
     * The given methods of the class of the failed test run again.
     *
     * @param methodName the method that runs the test, which may run other tests too, such as the other invocations of a parameterized test
     * @param relatedMethodNames the other methods that must run together with the method, such as the test methods that it depends on
     */
    public static TestRetrySelector methods(String methodName, Set<String> relatedMethodNames) {
        return new TestRetrySelector(null, null, methodName, relatedMethodNames);
    }

    public boolean isUniqueId() {
        return uniqueId != null;
    }

    public boolean isWholeClass() {
        return uniqueId == null && methodName == null;
    }

    @Nullable
    public String getSelectorClassName() {
        return selectorClassName;
    }

    @Nullable
    public String getUniqueId() {
        return uniqueId;
    }

    @Nullable
    public String getMethodName() {
        return methodName;
    }

    public Set<String> getRelatedMethodNames() {
        return relatedMethodNames;
    }

    @Override
    public String toString() {
        if (uniqueId != null) {
            return "TestRetrySelector{selectorClassName=" + selectorClassName + ", uniqueId=" + uniqueId + '}';
        }
        return isWholeClass() ? "TestRetrySelector{wholeClass}" : "TestRetrySelector{methodName=" + methodName + ", relatedMethodNames=" + relatedMethodNames + '}';
    }
}
