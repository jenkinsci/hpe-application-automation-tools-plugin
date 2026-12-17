/*
 *  Certain versions of software accessible here may contain branding from
 *  Hewlett-Packard Company (now HP Inc.) and Hewlett Packard Enterprise Company.
 *  This software was acquired by Micro Focus on September 1, 2017, and is now
 *  offered by OpenText.
 *  Any reference to the HP and Hewlett Packard Enterprise/HPE marks is historical
 *  in nature, and the HP and Hewlett Packard Enterprise/HPE marks are the
 *  property of their respective owners.
 *  OpenText is a trademark of Open Text.
 *  __________________________________________________________________
 *  MIT License
 *
 *  Copyright 2012-2026 Open Text.
 *
 *  The only warranties for products and services of Open Text and
 *  its affiliates and licensors ("Open Text") are as may be set forth
 *  in the express warranty statements accompanying such products and services.
 *  Nothing herein should be construed as constituting an additional warranty.
 *  Open Text shall not be liable for technical or editorial errors or
 *  omissions contained herein. The information contained herein is subject
 *  to change without notice.
 *
 *  Except as specifically indicated otherwise, this document contains
 *  confidential information and a valid license is required for possession,
 *  use or copying. If this work is provided to the U.S. Government,
 *  consistent with FAR 12.211 and 12.212, Commercial Computer Software,
 *  Computer Software Documentation, and Technical Data for Commercial Items are
 *  licensed to the U.S. Government under vendor's standard commercial license.
 *
 *  Unless required by applicable law or agreed to in writing, software
 *  distributed under the License is distributed on an "AS IS" BASIS,
 *  WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 *  See the License for the specific language governing permissions and
 *  limitations under the License.
 *  ___________________________________________________________________
 */
package com.microfocus.application.automation.tools.mi;

import hudson.EnvVars;
import hudson.FilePath;
import jenkins.util.SystemProperties;
import org.apache.commons.lang3.StringUtils;

import java.io.IOException;
import java.io.InputStream;
import java.io.Serial;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.regex.Pattern;

public final class MIAgentConstants {
    public static final String AUTE_HOME_ENV_VAR = "UFT_AUTE_HOME";

    // Result files under the workspace and under each run folder.
    public static final String RESULT_FOLDER = "mi-agent-results";
    public static final String MANIFEST_FILE_NAME = "manifest.json";
    public static final String RUN_STEPS_RESULT_FILE_NAME = "run_steps_result.json";
    public static final String IMAGES_FOLDER = "images";
    public static final String SCREENSHOT_GLOB = "screenshot_*.jpg";
    /** Screenshot file name; the {@code stepId} group is the run step the screenshot belongs to. */
    public static final Pattern SCREENSHOT_FILE_NAME = Pattern.compile("^screenshot_(?<stepId>[^_]+)_");

    // List node ids, e.g. list_node.run_native_status.passed.
    public static final String LIST_NODE_ID_PREFIX = EntityTypes.LIST_NODE + ".";
    public static final String RUN_NATIVE_STATUS_PREFIX = LIST_NODE_ID_PREFIX + "run_native_status.";

    // Largest byte[] the JVM reliably allocates.
    private static final long MAX_READ_BUFFER_BYTES = Integer.MAX_VALUE - 9L;

    /** Octane entity types used in REST payloads and metadata queries. */
    public static final class EntityTypes {
        public static final String LIST_NODE = "list_node";
        public static final String RUN_MANUAL = "run_manual";
        public static final String RUN_STEP = "run_step";

        private EntityTypes() {
        }
    }

    /** Octane entity fields used in the converted run payload, {@value #RUN_STEPS_RESULT_FILE_NAME} and REST updates. */
    public static final class EntityFields {
        public static final String ID = "id";
        public static final String TYPE = "type";
        public static final String NAME = "name";
        public static final String LOGICAL_NAME = "logical_name";
        public static final String DATA = "data";

        // Run
        public static final String NATIVE_STATUS = "native_status";
        public static final String DESCRIPTION = "description";
        public static final String DURATION = "duration";
        public static final String EXECUTION_RESULTS = "execution_results";
        public static final String RUN_STEPS = "run_steps";

        // Run step
        public static final String RESULT = "result";
        public static final String ACTUAL = "actual";

        // Attachment
        public static final String OWNER_RUN_STEP = "owner_run_step";

        private EntityFields() {
        }
    }

    /** {@value #MANIFEST_FILE_NAME} keys, written by {@code RunFromMiAgentBuilder} and read by {@link MIAgentResultPublisher}. */
    public static final class Manifest {
        public static final String SCHEMA_VERSION = "schemaVersion";
        public static final String SCHEMA_VERSION_1_0 = "1.0";
        public static final List<String> SUPPORTED_SCHEMA_VERSIONS = List.of(SCHEMA_VERSION_1_0);

        public static final String GENERATED_AT_EPOCH_MILLIS = "generatedAtEpochMillis";
        public static final String EXECUTOR_ID = "executorId";
        public static final String EXECUTOR_LOGICAL_NAME = "executorLogicalName";
        public static final String CONFIGURATION_ID = "configurationId";
        public static final String WORKSPACE_ID = "workspaceId";

        public static final String RUNS = "runs";
        public static final String TOTAL_RUNS = "totalRuns";
        public static final String FAILED_RUNS = "failedRuns";

        // Keys of each runs[] entry.
        public static final String RUN_ID = "runId";
        public static final String RUN_FOLDER = "runFolder";
        public static final String RUN_STEPS_RESULT_FILE = "runStepsResultFile";

        private Manifest() {
        }
    }

    /** Size limits that keep result publication within controller memory; each can be overridden with its Jenkins system property. */
    public static final class Limits {
        private static final String PROPERTY_PREFIX = MIAgentConstants.class.getName() + ".";

        /** Reads of {@code manifest.json} and {@code run_steps_result.json}; a larger file fails publication. */
        public static final String MAX_RESULT_FILE_SIZE_PROPERTY = PROPERTY_PREFIX + "maxResultFileSizeBytes";
        public static final long DEFAULT_MAX_RESULT_FILE_SIZE_BYTES = 10L * 1024 * 1024;

        /**
         * One screenshot, matching the execution service default {@code attachment.max.size}; larger ones are skipped.
         * Values above the publisher's bulk request size are capped to it.
         */
        public static final String MAX_ATTACHMENT_SIZE_PROPERTY = PROPERTY_PREFIX + "maxAttachmentSizeBytes";
        public static final long DEFAULT_MAX_ATTACHMENT_SIZE_BYTES = 1024L * 1024;

        /** All screenshots of one build, across its runs; the rest are skipped. */
        public static final String MAX_BUILD_ATTACHMENTS_SIZE_PROPERTY = PROPERTY_PREFIX + "maxBuildAttachmentsSizeBytes";
        public static final long DEFAULT_MAX_BUILD_ATTACHMENTS_SIZE_BYTES = 500L * 1024 * 1024;

        private Limits() {
        }

        public static long maxResultFileSizeBytes() {
            return SystemProperties.getLong(MAX_RESULT_FILE_SIZE_PROPERTY, DEFAULT_MAX_RESULT_FILE_SIZE_BYTES);
        }

        public static long maxAttachmentSizeBytes() {
            return SystemProperties.getLong(MAX_ATTACHMENT_SIZE_PROPERTY, DEFAULT_MAX_ATTACHMENT_SIZE_BYTES);
        }

        public static long maxBuildAttachmentsSizeBytes() {
            return SystemProperties.getLong(MAX_BUILD_ATTACHMENTS_SIZE_PROPERTY, DEFAULT_MAX_BUILD_ATTACHMENTS_SIZE_BYTES);
        }
    }

    private MIAgentConstants() {
        // Prevent instantiation
    }

    public static FilePath resultRoot(FilePath workspace) {
        return workspace.child(RESULT_FOLDER);
    }

    /**
     * Reads a UTF-8 result file, reading at most {@link Limits#maxResultFileSizeBytes()} + 1 bytes so an oversized
     * file cannot exhaust controller memory.
     *
     * @throws ResultFileTooLargeException when the file is larger than the limit
     */
    public static String readResultFile(FilePath file) throws IOException, InterruptedException {
        long limit = Math.max(0L, Limits.maxResultFileSizeBytes());
        int readLimit = (int) Math.min(limit, MAX_READ_BUFFER_BYTES);
        try (InputStream in = file.read()) {
            byte[] content = in.readNBytes(readLimit + 1);
            if (content.length > readLimit) {
                throw new ResultFileTooLargeException("%s is larger than the %s byte limit (system property %s)."
                        .formatted(file.getRemote(), readLimit, Limits.MAX_RESULT_FILE_SIZE_PROPERTY));
            }
            return new String(content, StandardCharsets.UTF_8);
        }
    }

    public static final class ResultFileTooLargeException extends IOException {
        @Serial
        private static final long serialVersionUID = 1L;

        public ResultFileTooLargeException(String message) {
            super(message);
        }
    }

    /**
     * Resolves the installed runner using the agent process environment, not job overrides.
     * Restart the Jenkins agent after the installer sets {@code UFT_AUTE_HOME}.
     */
    public static FilePath resolveRunnerExecutable(FilePath workspace) throws IOException, InterruptedException {
        EnvVars agentEnvironment = EnvVars.getRemote(workspace.getChannel());
        String auteHome = StringUtils.trimToNull(agentEnvironment.get(AUTE_HOME_ENV_VAR));
        if (auteHome == null) {
            throw new IOException("[AuTe][ERROR] UFT_AUTE_HOME is not set in the Jenkins agent environment. "
                    + "Install Autonomous Tester and restart the Jenkins agent.");
        }

        FilePath runner = new FilePath(workspace.getChannel(), auteHome)
                .child("mi-agent")
                .child("mi-agent.exe");
        if (!runner.exists() || runner.isDirectory()) {
            throw new IOException("[AuTe][ERROR] mi-agent.exe not found at installer location: %s"
                    .formatted(runner.getRemote()));
        }
        return runner;
    }
}
