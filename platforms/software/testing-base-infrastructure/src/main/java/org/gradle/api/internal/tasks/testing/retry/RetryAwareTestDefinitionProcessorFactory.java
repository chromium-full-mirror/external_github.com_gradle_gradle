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

import org.gradle.api.internal.tasks.testing.RequiresTestFrameworkTestDefinitionProcessor;
import org.gradle.api.internal.tasks.testing.TestCompleteEvent;
import org.gradle.api.internal.tasks.testing.TestDefinition;
import org.gradle.api.internal.tasks.testing.TestDefinitionProcessor;
import org.gradle.api.internal.tasks.testing.TestDescriptorInternal;
import org.gradle.api.internal.tasks.testing.TestResultProcessor;
import org.gradle.api.internal.tasks.testing.TestStartEvent;
import org.gradle.api.internal.tasks.testing.WorkerTestDefinitionProcessorFactory;
import org.gradle.api.tasks.testing.TestFailure;
import org.gradle.api.tasks.testing.TestMetadataEvent;
import org.gradle.api.tasks.testing.TestOutputEvent;
import org.gradle.internal.actor.ActorFactory;
import org.gradle.internal.id.IdGenerator;
import org.gradle.internal.time.Clock;

import java.io.Serializable;
import java.time.Instant;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Makes the test workers of a test framework report how the tests of each test class are retried,
 * by publishing a {@link TestClassRetryEvent} for the classes that are not retried in the default way.
 *
 * <p>The decision needs the annotations of the test classes, which only the test workers have loaded.</p>
 */
public final class RetryAwareTestDefinitionProcessorFactory<D extends TestDefinition> implements WorkerTestDefinitionProcessorFactory<D>, Serializable {
    private final WorkerTestDefinitionProcessorFactory<D> delegate;
    private final TestRetryClassCriteria criteria;
    private final Map<String, Set<String>> uniqueIdsBySelectorClassName;

    /**
     * @param uniqueIdsBySelectorClassName the tests to run for a test class, for the classes whose failed tests can be selected by a unique identifier
     */
    public RetryAwareTestDefinitionProcessorFactory(WorkerTestDefinitionProcessorFactory<D> delegate, TestRetryClassCriteria criteria, Map<String, Set<String>> uniqueIdsBySelectorClassName) {
        this.delegate = delegate;
        this.criteria = criteria;
        this.uniqueIdsBySelectorClassName = new HashMap<String, Set<String>>();
        for (Map.Entry<String, Set<String>> entry : uniqueIdsBySelectorClassName.entrySet()) {
            this.uniqueIdsBySelectorClassName.put(entry.getKey(), new HashSet<String>(entry.getValue()));
        }
    }

    @Override
    public TestDefinitionProcessor<D> create(IdGenerator<?> idGenerator, ActorFactory actorFactory, Clock clock) {
        TestDefinitionProcessor<D> processor = delegate.create(idGenerator, actorFactory, clock);
        if (processor instanceof RetrySelectorAwareTestDefinitionProcessor) {
            ((RetrySelectorAwareTestDefinitionProcessor) processor).useRetrySelectors(uniqueIdsBySelectorClassName);
        }
        return new RetryAwareTestDefinitionProcessor<D>(processor, criteria, clock);
    }

    private static final class RetryAwareTestDefinitionProcessor<D extends TestDefinition> implements RequiresTestFrameworkTestDefinitionProcessor<D> {
        private final TestDefinitionProcessor<D> delegate;
        private final TestRetryClassCriteria criteria;
        private final Clock clock;

        RetryAwareTestDefinitionProcessor(TestDefinitionProcessor<D> delegate, TestRetryClassCriteria criteria, Clock clock) {
            this.delegate = delegate;
            this.criteria = criteria;
            this.clock = clock;
        }

        @Override
        public void assertTestFrameworkAvailable() {
            if (delegate instanceof RequiresTestFrameworkTestDefinitionProcessor) {
                ((RequiresTestFrameworkTestDefinitionProcessor<D>) delegate).assertTestFrameworkAvailable();
            }
        }

        @Override
        public void startProcessing(TestResultProcessor resultProcessor) {
            // The test processors load the test classes with the context class loader
            TestClassRetryInspector inspector = new TestClassRetryInspector(Thread.currentThread().getContextClassLoader(), criteria);
            delegate.startProcessing(new ClassRetryReportingTestResultProcessor(resultProcessor, inspector, clock));
        }

        @Override
        public void processTestDefinition(D testDefinition) {
            delegate.processTestDefinition(testDefinition);
        }

        @Override
        public void stop() {
            delegate.stop();
        }

        @Override
        public void stopNow() {
            delegate.stopNow();
        }
    }

    private static final class ClassRetryReportingTestResultProcessor implements TestResultProcessor {
        private final TestResultProcessor delegate;
        private final TestClassRetryInspector inspector;
        private final Clock clock;
        private final Set<String> inspectedClasses = ConcurrentHashMap.newKeySet();

        ClassRetryReportingTestResultProcessor(TestResultProcessor delegate, TestClassRetryInspector inspector, Clock clock) {
            this.delegate = delegate;
            this.inspector = inspector;
            this.clock = clock;
        }

        @Override
        public void started(TestDescriptorInternal test, TestStartEvent event) {
            delegate.started(test, event);
            String className = test.getClassName();
            if (className != null && !className.isEmpty() && inspectedClasses.add(className)) {
                boolean retryable = inspector.isRetryable(className);
                boolean retriedAsWhole = inspector.isRetriedAsWhole(className);
                if (!retryable || retriedAsWhole) {
                    delegate.published(test.getId(), new TestClassRetryEvent(Instant.ofEpochMilli(clock.getCurrentTime()), className, retryable, retriedAsWhole));
                }
            }
        }

        @Override
        public void completed(Object testId, TestCompleteEvent event) {
            delegate.completed(testId, event);
        }

        @Override
        public void output(Object testId, TestOutputEvent event) {
            delegate.output(testId, event);
        }

        @Override
        public void failure(Object testId, TestFailure result) {
            delegate.failure(testId, result);
        }

        @Override
        public void published(Object testId, TestMetadataEvent event) {
            delegate.published(testId, event);
        }
    }
}
