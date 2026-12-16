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
 * Tells the build process how the test framework can select a failed test, so that exactly this test can be retried.
 *
 * <p>Published by a test worker for a failed test, before the failure.
 * It is consumed by the test retry in the build process and is not a result of the test.</p>
 */
public final class TestRetrySelectorEvent implements TestMetadataEvent {
    private final Instant logTime;
    private final String selectorClassName;
    private final String uniqueId;

    public TestRetrySelectorEvent(Instant logTime, String selectorClassName, String uniqueId) {
        this.logTime = logTime;
        this.selectorClassName = selectorClassName;
        this.uniqueId = uniqueId;
    }

    @Override
    public Instant getLogTime() {
        return logTime;
    }

    /**
     * The name of the test class that is the root of the test. This is the class that a test worker processes when it runs the test.
     */
    public String getSelectorClassName() {
        return selectorClassName;
    }

    /**
     * The unique identifier of the test for the test framework.
     */
    public String getUniqueId() {
        return uniqueId;
    }

    @Override
    public String toString() {
        return "TestRetrySelectorEvent{selectorClassName=" + selectorClassName + ", uniqueId=" + uniqueId + '}';
    }
}
