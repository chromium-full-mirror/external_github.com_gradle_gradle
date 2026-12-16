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

import java.util.Map;
import java.util.Set;

/**
 * Implemented by the test definition processor of a test framework that can select a single test by a unique identifier.
 */
public interface RetrySelectorAwareTestDefinitionProcessor {

    /**
     * Makes this processor publish a {@link TestRetrySelectorEvent} for each failed test that it can select,
     * and only run the given tests of the test classes that have such selectors.
     * Called before the processing starts.
     *
     * @param uniqueIdsBySelectorClassName the tests to run for a test class, empty when all tests of all processed classes run
     */
    void useRetrySelectors(Map<String, Set<String>> uniqueIdsBySelectorClassName);
}
