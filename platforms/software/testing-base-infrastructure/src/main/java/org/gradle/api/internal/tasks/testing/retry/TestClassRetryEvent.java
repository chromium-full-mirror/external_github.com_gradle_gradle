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

import org.gradle.api.tasks.testing.TestMetadataEvent;

import java.time.Instant;

/**
 * Tells the build process how the tests of a test class are retried, when that differs from the default.
 * By default, the tests of a class may be retried, and only the failed tests of the class are retried.
 *
 * <p>Published by a test worker for the first test of a class that it starts.
 * It is consumed by the test retry in the build process and is not a result of the test.</p>
 */
public final class TestClassRetryEvent implements TestMetadataEvent {
    private final Instant logTime;
    private final String className;
    private final boolean retryable;
    private final boolean retriedAsWhole;

    public TestClassRetryEvent(Instant logTime, String className, boolean retryable, boolean retriedAsWhole) {
        this.logTime = logTime;
        this.className = className;
        this.retryable = retryable;
        this.retriedAsWhole = retriedAsWhole;
    }

    @Override
    public Instant getLogTime() {
        return logTime;
    }

    public String getClassName() {
        return className;
    }

    /**
     * Whether the failed tests of the class may be retried.
     */
    public boolean isRetryable() {
        return retryable;
    }

    /**
     * Whether all tests of the class are retried when one of them failed.
     */
    public boolean isRetriedAsWhole() {
        return retriedAsWhole;
    }

    @Override
    public String toString() {
        return "TestClassRetryEvent{className=" + className + ", retryable=" + retryable + ", retriedAsWhole=" + retriedAsWhole + '}';
    }
}
