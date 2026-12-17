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
package com.microfocus.application.automation.tools.run;

import com.cloudbees.plugins.credentials.CredentialsProvider;
import com.hp.octane.integrations.executor.TestsToRunConverter;
import com.microfocus.application.automation.tools.mi.AuTeAplsLicenseCredentials;
import com.microfocus.application.automation.tools.mi.AuTeConfigurationStore;
import com.microfocus.application.automation.tools.mi.AuTeFolderCredentials;
import com.microfocus.application.automation.tools.mi.AuTeJsonCredentials;
import com.microfocus.application.automation.tools.mi.AuTeLlmCredentials;
import com.microfocus.application.automation.tools.mi.AuTeSetupFailure;
import com.microfocus.application.automation.tools.mi.MIAgentConstants;
import com.microfocus.application.automation.tools.mi.MIAgentConstants.EntityFields;
import com.microfocus.application.automation.tools.mi.MIAgentConstants.EntityTypes;
import com.microfocus.application.automation.tools.mi.MIAgentConstants.Manifest;
import com.microfocus.application.automation.tools.mi.MIAgentConstants.ResultFileTooLargeException;
import com.microfocus.application.automation.tools.mi.MIAgentBuildAction;
import com.microfocus.application.automation.tools.mi.MIAgentResultPublisher;
import com.microfocus.application.automation.tools.settings.MiAgentGlobalConfiguration;
import hudson.AbortException;
import hudson.EnvVars;
import hudson.Extension;
import hudson.FilePath;
import hudson.Launcher;
import hudson.model.AbstractProject;
import hudson.model.Result;
import hudson.model.Run;
import hudson.model.TaskListener;
import hudson.tasks.BuildStepDescriptor;
import hudson.tasks.Builder;
import hudson.util.ArgumentListBuilder;
import jenkins.tasks.SimpleBuildStep;
import net.minidev.json.JSONArray;
import net.minidev.json.JSONObject;
import net.minidev.json.JSONValue;
import org.apache.commons.io.output.TeeOutputStream;
import org.apache.commons.lang3.StringUtils;
import org.jenkinsci.Symbol;
import org.kohsuke.stapler.DataBoundConstructor;
import org.kohsuke.stapler.DataBoundSetter;

import javax.annotation.Nonnull;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Build step that executes Autonomous Tester (AuTe) runs from the converted tests payload.
 *
 * <p>The converter ({@code TestsToRunConverterBuilder} with {@code MF_MI_AGENT}) provides a
 * manifest where each item under {@code data[]} is a manual run payload including its
 * {@code run_steps}. For each run, this builder pipes one JSON document to mi-agent.exe over stdin:
 * {@code CONFIGURATION} holds the shared space default configuration, the LLM endpoint and APLS license
 * resolved from Jenkins folder credentials and the run output directory; {@code RUN_TEST} holds the run payload unchanged.
 * A manifest consumed by {@link MIAgentResultPublisher} is written at the end.</p>
 */
public class RunFromMiAgentBuilder extends Builder implements SimpleBuildStep {

    private static final String RUN_STEPS_RESULT_FILE_NAME = MIAgentConstants.RUN_STEPS_RESULT_FILE_NAME;
    private static final String MANIFEST_FILE_NAME = MIAgentConstants.MANIFEST_FILE_NAME;

    private static final String AU_TESTER_CONFIGURATION_FIELD = "au_tester_configuration";
    private static final String LLM_MODELS_FIELD = "LLM_MODELS";
    private static final String ENDPOINT_PARAM_NAME_FIELD = "ENDPOINT_PARAM_NAME";
    private static final String LLM_VENDOR_FIELD = "LLM_VENDOR";
    private static final String LLM_AUTH_METHOD_FIELD = "LLM_AUTH_METHOD";
    private static final String LLM_CREDENTIALS_FIELD = "LLM_CREDENTIALS";

    private static final String CONFIGURATION_BLOCK = "CONFIGURATION";
    private static final String RUN_TEST_BLOCK = "RUN_TEST";
    private static final String LLM_ENDPOINT_BLOCK = "LLM_ENDPOINT";
    private static final String APLS_LICENSE_BLOCK = "APLS_LICENSE";
    private static final String ENVIRONMENT_BLOCK = "ENVIRONMENT";
    private static final String OUTPUT_DIR_FIELD = "OUTPUT_DIR";
    private static final String EXECUTION_RECORDING_ENABLED = "EXECUTION_RECORDING_ENABLED";

    private static final String RUN_NATIVE_STATUS_PREFIX = MIAgentConstants.RUN_NATIVE_STATUS_PREFIX;
    private static final String SKIPPED_NATIVE_STATUS_ID = RUN_NATIVE_STATUS_PREFIX + "skipped";
    private static final String SKIPPED_STATUS_NAME = "Skipped";
    private static final String FAILED_STATUS_NAME = "Failed";
    private static final String SKIPPED_STEP_MESSAGE = "This run step was skipped";
    private static final String TEST_NAME_FIELD = "test_name";
    private static final String ERROR_PREFIX = "ErrorCode: ";

    private static final String TEST_DIVIDER = "-".repeat(80);
    private static final String SUMMARY_DIVIDER = "=".repeat(80);

    private String executorId;
    private String executorLogicalName;
    private String configurationId;
    private String workspaceId;

    @DataBoundConstructor
    public RunFromMiAgentBuilder() {
    }

    @DataBoundSetter
    public void setExecutorId(String executorId) {
        this.executorId = executorId;
    }

    @DataBoundSetter
    public void setExecutorLogicalName(String executorLogicalName) {
        this.executorLogicalName = executorLogicalName;
    }

    @DataBoundSetter
    public void setConfigurationId(String configurationId) {
        this.configurationId = configurationId;
    }

    @DataBoundSetter
    public void setWorkspaceId(String workspaceId) {
        this.workspaceId = workspaceId;
    }

    @Override
    public void perform(@Nonnull Run<?, ?> build,
                        @Nonnull FilePath workspace,
                        @Nonnull Launcher launcher,
                        @Nonnull TaskListener listener) throws IOException, InterruptedException {

        PrintStream log = listener.getLogger();
        if (build.getAction(MIAgentBuildAction.class) == null) {
            build.addAction(new MIAgentBuildAction(executorId, executorLogicalName, configurationId, workspaceId));
        }
        log.println("[AuTe] Tagged build as Autonomous Tester run.");

        JSONArray data;
        String defaultConfiguration;
        FilePath resultRoot = MIAgentConstants.resultRoot(workspace);
        try {
            data = resolveConvertedRuns(build, listener);
            if (data.isEmpty()) {
                return;
            }
            defaultConfiguration = readDefaultConfiguration(workspace);
            if (resultRoot.exists()) {
                resultRoot.deleteRecursive();
            }
            resultRoot.mkdirs();
        } catch (IOException e) {
            throw setupFailure(build, e);
        }

        JSONArray manifestRuns = new JSONArray();
        Map<String, Integer> statusCounts = new LinkedHashMap<>();
        List<String> testResults = new ArrayList<>();
        int failures = 0;
        for (Object o : data) {
            if (!(o instanceof JSONObject runData)) {
                continue;
            }
            String runId = String.valueOf(runData.get(EntityFields.ID));
            if (StringUtils.isBlank(runId) || "null".equalsIgnoreCase(runId)) {
                log.println("[AuTe][WARN] Skipping run with missing id.");
                continue;
            }

            String testName = StringUtils.firstNonBlank(runData.getAsString(TEST_NAME_FIELD), runData.getAsString(EntityFields.NAME), "Run " + runId);
            log.println(TEST_DIVIDER);
            log.println("Running test: %s (run %s)".formatted(testName, runId));

            FilePath runFolder = resultRoot.child(runId);
            runFolder.mkdirs();

            RunOutcome outcome = null;
            try {
                String llmLogicalName = extractLlmLogicalName(runData);
                JSONObject llmEndpoint = resolveLlmEndpoint(build, log, runId, llmLogicalName);
                JSONObject aplsLicense = resolveAplsLicense(build, log, runId);
                JSONObject stdinDocument = buildStdinDocument(defaultConfiguration, llmEndpoint, aplsLicense, runData, runFolder);
                outcome = executeRunner(stdinDocument, build, workspace, launcher, listener, log);
            } catch (IOException e) {
                log.println(e.getMessage());
                synthesizeSkippedResult(runFolder, runData, e.getMessage());
                failures++;
            }

            if (outcome != null && !runFolder.child(RUN_STEPS_RESULT_FILE_NAME).exists()) {
                String detailedError = outcome.errorLine();
                String runErrorMessage = detailedError != null ? detailedError
                        : "Autonomous Tester exited with code %s and did not produce %s"
                        .formatted(outcome.exitCode(), RUN_STEPS_RESULT_FILE_NAME);
                log.println("[AuTe][WARN] %s".formatted(runErrorMessage));
                synthesizeSkippedResult(runFolder, runData, runErrorMessage);
                failures++;
            }

            manifestRuns.add(buildRunManifestEntry(runId, runFolder));

            String status = readRunStatus(runFolder);
            log.println("Test result: %s".formatted(status));
            statusCounts.merge(status, 1, Integer::sum);
            testResults.add("%s : %s (run %s)".formatted(status, testName, runId));
        }

        if (!testResults.isEmpty()) {
            log.println(SUMMARY_DIVIDER);
            log.println("Run status: total tests: %s, %s".formatted(testResults.size(), statusCounts.entrySet().stream()
                    .map(entry -> "%s: %s".formatted(entry.getKey().toLowerCase(Locale.ROOT), entry.getValue()))
                    .collect(Collectors.joining(", "))));
            testResults.forEach(log::println);
            log.println(SUMMARY_DIVIDER);
        }

        JSONObject manifest = new JSONObject();
        manifest.put(Manifest.SCHEMA_VERSION, Manifest.SCHEMA_VERSION_1_0);
        manifest.put(Manifest.GENERATED_AT_EPOCH_MILLIS, System.currentTimeMillis());
        manifest.put(Manifest.EXECUTOR_ID, executorId);
        manifest.put(Manifest.EXECUTOR_LOGICAL_NAME, executorLogicalName);
        manifest.put(Manifest.CONFIGURATION_ID, configurationId);
        manifest.put(Manifest.WORKSPACE_ID, workspaceId);
        manifest.put(Manifest.RUNS, manifestRuns);
        manifest.put(Manifest.TOTAL_RUNS, manifestRuns.size());
        manifest.put(Manifest.FAILED_RUNS, failures);
        resultRoot.child(MANIFEST_FILE_NAME).write(manifest.toJSONString(), "UTF-8");

        if (failures > 0) {
            build.setResult(Result.FAILURE);
        }
    }

    /**
     * Same contract as the configuration snapshot and preflight steps: nothing ran, so the result publisher
     * reports the reason on every test run as skipped instead of leaving the runs untouched.
     */
    private static AbortException setupFailure(Run<?, ?> build, IOException cause) {
        String reason = StringUtils.defaultIfBlank(cause.getMessage(), cause.toString());
        build.addAction(new AuTeSetupFailure(reason));
        AbortException abort = new AbortException(reason);
        abort.initCause(cause);
        return abort;
    }

    /**
     * Reads the converted-tests payload from the build environment and returns its {@code data[]} runs.
     *
     * @return the runs to execute, or an empty array when there is nothing to run
     * @throws IOException when the payload is present but malformed
     */
    private JSONArray resolveConvertedRuns(Run<?, ?> build, TaskListener listener) throws IOException {
        PrintStream log = listener.getLogger();
        String converted = null;
        try {
            EnvVars env = build.getEnvironment(listener);
            if (env != null) {
                converted = env.get(TestsToRunConverter.DEFAULT_TESTS_TO_RUN_CONVERTED_PARAMETER);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            log.println("[AuTe][WARN] Interrupted while reading build environment: %s".formatted(e.getMessage()));
        } catch (IOException e) {
            log.println("[AuTe][WARN] Failed to read build environment: %s".formatted(e.getMessage()));
        }

        if (StringUtils.isBlank(converted)) {
            log.println("[AuTe] No Autonomous Tester tests were found.");
            return new JSONArray();
        }

        Object parsed = JSONValue.parse(converted);
        if (!(parsed instanceof JSONObject payload)) {
            throw new IOException("[AuTe][ERROR] Converted tests payload is not a JSON object.");
        }

        Object data = payload.get(EntityFields.DATA);
        if (data == null) {
            log.println("[AuTe] Converted tests payload contains no runs.");
            return new JSONArray();
        }
        if (!(data instanceof JSONArray runs)) {
            throw new IOException("[AuTe][ERROR] Converted tests payload 'data' is not a JSON array.");
        }
        if (runs.isEmpty()) {
            log.println("[AuTe] Converted tests payload contains no runs.");
        }
        return runs;
    }

    /** Resolves the LLM endpoint named by the run (or the Autonomous Tester settings default). */
    private JSONObject resolveLlmEndpoint(Run<?, ?> build, PrintStream log, String runId, String logicalName) throws IOException {
        if (StringUtils.isBlank(logicalName)) {
            throw new IOException("[AuTe][ERROR] Run %s has no '%s' in '%s' and no default is set in the Autonomous Tester settings. It must name an Autonomous Tester LLM Configuration credential."
                .formatted(runId, ENDPOINT_PARAM_NAME_FIELD, LLM_MODELS_FIELD));
        }
        JSONObject endpoint = readFolderCredentialsJson(build, log, runId, AuTeLlmCredentials.class, logicalName);
        requireNonBlankField(endpoint, LLM_VENDOR_FIELD, runId, logicalName);
        requireNonBlankField(endpoint, LLM_AUTH_METHOD_FIELD, runId, logicalName);
        requireNonBlankField(endpoint, LLM_CREDENTIALS_FIELD, runId, logicalName);
        return endpoint;
    }

    private static void requireNonBlankField(JSONObject endpoint, String field, String runId, String logicalName) throws IOException {
        if (!(endpoint.get(field) instanceof String value) || StringUtils.isBlank(value)) {
            throw new IOException("[AuTe][ERROR] Run %s: LLM credential '%s' must contain a non-blank string field '%s'."
                    .formatted(runId, logicalName, field));
        }
    }

    /** Resolves the APLS license named in the Autonomous Tester settings; the run fails when no name is set. */
    private JSONObject resolveAplsLicense(Run<?, ?> build, PrintStream log, String runId) throws IOException {
        String logicalName = MiAgentGlobalConfiguration.getInstance().getAplsLicenseParamName();
        if (StringUtils.isBlank(logicalName)) {
            throw new IOException("[AuTe][ERROR] Run %s: no APLS license parameter name is set in the Autonomous Tester settings. It must name an Autonomous Tester APLS License Configuration credential."
                .formatted(runId));
        }
        return readFolderCredentialsJson(build, log, runId, AuTeAplsLicenseCredentials.class, logicalName);
    }

    /** Finds credential {@code id} of {@code type} in the job's folders and returns its JSON object. */
    private JSONObject readFolderCredentialsJson(Run<?, ?> build, PrintStream log, String runId,
                                                 Class<? extends AuTeJsonCredentials> type, String id) throws IOException {
        AuTeFolderCredentials match = AuTeFolderCredentials.get(build.getParent(), type, id);
        CredentialsProvider.track(build, match.credentials());
        log.println("[AuTe] Run %s: credential '%s' selected from folder '%s'."
                .formatted(runId, id, match.folder().getFullName()));
        return match.credentials().readJson();
    }

    /** Octane value first, then the Jenkins global default; null when neither is set. */
    private String extractLlmLogicalName(JSONObject runData) {
        // Null when no default is configured in the Jenkins global settings.
        String defaultName = MiAgentGlobalConfiguration.getInstance().getEndpointParamName();

        if (runData.get(AU_TESTER_CONFIGURATION_FIELD) instanceof JSONObject configuration
                && configuration.get(LLM_MODELS_FIELD) instanceof JSONObject llmModels) {
            Object endpointParamName = llmModels.get(ENDPOINT_PARAM_NAME_FIELD);
            if (endpointParamName != null && StringUtils.isNotBlank(String.valueOf(endpointParamName))) {
                return String.valueOf(endpointParamName).trim();
            }
        }
        return defaultName;
    }

    /** Reads the shared space default configuration copied into the workspace by {@link AuTeConfigurationSnapshotBuilder}. */
    private String readDefaultConfiguration(FilePath workspace) throws IOException, InterruptedException {
        FilePath file = workspace.child(AuTeConfigurationStore.SNAPSHOT_PATH);
        if (!file.exists()) {
            throw new IOException("[AuTe][ERROR] Shared space default configuration not found at %s"
                .formatted(file.getRemote()));
        }
        String content = file.readToString();
        Object parsed = JSONValue.parse(content);
        if (!(parsed instanceof JSONObject config)) {
            throw new IOException("[AuTe][ERROR] Shared space default configuration at %s must contain a JSON object."
                .formatted(file.getRemote()));
        }
        if (!(config.get(LLM_MODELS_FIELD) instanceof JSONObject)) {
            throw new IOException("[AuTe][ERROR] Shared space default configuration at %s must contain an '%s' JSON object."
                .formatted(file.getRemote(), LLM_MODELS_FIELD));
        }
        return content;
    }

    private JSONObject buildStdinDocument(String defaultConfiguration,
                                          JSONObject llmEndpoint,
                                          JSONObject aplsLicense,
                                          JSONObject runData,
                                          FilePath runFolder) {
        // Parsed per run so each run gets its own copy of the default configuration
        JSONObject config = (JSONObject) JSONValue.parse(defaultConfiguration);
        config.put(LLM_ENDPOINT_BLOCK, llmEndpoint);
        config.put(APLS_LICENSE_BLOCK, aplsLicense);
        JSONObject environment;
        if (config.get(ENVIRONMENT_BLOCK) instanceof JSONObject existing) {
            environment = existing;
        } else {
            environment = new JSONObject();
            config.put(ENVIRONMENT_BLOCK, environment);
        }
        environment.put(OUTPUT_DIR_FIELD, runFolder.getRemote());
        environment.put(EXECUTION_RECORDING_ENABLED, false);

        JSONObject document = new JSONObject();
        document.put(CONFIGURATION_BLOCK, config);
        document.put(RUN_TEST_BLOCK, runData);
        return document;
    }

    private RunOutcome executeRunner(JSONObject stdinDocument,
                              Run<?, ?> build,
                              FilePath workspace,
                              Launcher launcher,
                              TaskListener listener,
                              PrintStream log) throws IOException, InterruptedException {
        FilePath runner = resolveRunnerExecutable(workspace);
        ArgumentListBuilder args = new ArgumentListBuilder();
        args.add(runner.getRemote());
        log.println("[AuTe] Resolved executable: %s".formatted(runner.getRemote()));

        EnvVars environment = new EnvVars(build.getEnvironment(listener));

        byte[] stdinBytes = stdinDocument.toJSONString().getBytes(StandardCharsets.UTF_8);

        // Tee stdout so its error diagnostic can be recovered after the process exits.
        ErrorLineCapture errorCapture = new ErrorLineCapture();
        PrintStream teeStream = new PrintStream(new TeeOutputStream(log, errorCapture), true, StandardCharsets.UTF_8);

        int exitCode = launcher.launch().cmds(args)
                .envs(environment)
                .stdin(new ByteArrayInputStream(stdinBytes))
                .stdout(teeStream).pwd(workspace).join();

        log.println("[AuTe] Exit code: %s".formatted(exitCode));
        return new RunOutcome(exitCode, errorCapture.errorLine());
    }

    /** Exit code paired with the first mi-agent console line containing {@value #ERROR_PREFIX}, if any. */
    private record RunOutcome(int exitCode, String errorLine) {
    }

    /**
     * Keeps only the first stdout line containing {@value #ERROR_PREFIX}, so a long or chatty run cannot grow
     * controller memory; the full output still goes to the build log.
     */
    static final class ErrorLineCapture extends OutputStream {
        private static final int MAX_LINE_BYTES = 16 * 1024;

        private final ByteArrayOutputStream line = new ByteArrayOutputStream();
        private String errorLine;

        @Override
        public synchronized void write(int b) {
            if (errorLine != null) {
                return;
            }
            if (b == '\n') {
                inspectLine();
            } else if (line.size() < MAX_LINE_BYTES) {
                line.write(b);
            }
        }

        @Override
        public synchronized void write(@Nonnull byte[] b, int off, int len) {
            for (int i = off; i < off + len && errorLine == null; i++) {
                write(b[i]);
            }
        }

        /** The matching line, checking a last line that has no trailing newline; {@code null} if none. */
        synchronized String errorLine() {
            if (errorLine == null) {
                inspectLine();
            }
            return errorLine;
        }

        private void inspectLine() {
            String text = line.toString(StandardCharsets.UTF_8).strip();
            line.reset();
            if (text.contains(ERROR_PREFIX)) {
                errorLine = text;
            }
        }
    }

    /** Native status of the run result, e.g. {@code Passed}; {@code Failed} when missing or unreadable, as the publisher reports it. */
    private String readRunStatus(FilePath runFolder) throws IOException, InterruptedException {
        String content;
        try {
            content = MIAgentConstants.readResultFile(runFolder.child(RUN_STEPS_RESULT_FILE_NAME));
        } catch (ResultFileTooLargeException e) {
            return FAILED_STATUS_NAME;
        }
        if (JSONValue.parse(content) instanceof JSONObject result
                && result.get(EntityFields.NATIVE_STATUS) instanceof JSONObject status) {
            String id = StringUtils.firstNonBlank(status.getAsString(EntityFields.ID), status.getAsString(EntityFields.LOGICAL_NAME));
            if (StringUtils.startsWith(id, RUN_NATIVE_STATUS_PREFIX)) {
                return StringUtils.capitalize(id.substring(RUN_NATIVE_STATUS_PREFIX.length()).replace('_', ' '));
            }
            return StringUtils.defaultIfBlank(status.getAsString(EntityFields.NAME), FAILED_STATUS_NAME);
        }
        return FAILED_STATUS_NAME;
    }

    private FilePath resolveRunnerExecutable(FilePath workspace) throws IOException, InterruptedException {
        return MIAgentConstants.resolveRunnerExecutable(workspace);
    }

    private void synthesizeSkippedResult(FilePath runFolder, JSONObject runStepsInput, String message) throws IOException, InterruptedException {
        JSONObject skippedStatus = buildSkippedStatus();

        JSONArray skippedSteps = new JSONArray();
        if (runStepsInput.get(EntityFields.RUN_STEPS) instanceof JSONObject runSteps
                && runSteps.get(EntityFields.DATA) instanceof JSONArray inputSteps) {
            for (Object o : inputSteps) {
                if (!(o instanceof JSONObject source)) {
                    continue;
                }
                JSONObject step = new JSONObject();
                step.put(EntityFields.TYPE, source.get(EntityFields.TYPE));
                step.put(EntityFields.ID, source.get(EntityFields.ID));
                step.put(EntityFields.RESULT, skippedStatus);
                step.put(EntityFields.ACTUAL, SKIPPED_STEP_MESSAGE);
                skippedSteps.add(step);
            }
        }

        JSONObject result = new JSONObject();
        result.put(EntityFields.TYPE, runStepsInput.get(EntityFields.TYPE));
        result.put(EntityFields.ID, runStepsInput.get(EntityFields.ID));
        result.put(EntityFields.NATIVE_STATUS, skippedStatus);
        result.put(EntityFields.DESCRIPTION, message);
        JSONObject steps = new JSONObject();
        steps.put(EntityFields.DATA, skippedSteps);
        result.put(EntityFields.RUN_STEPS, steps);
        runFolder.child(RUN_STEPS_RESULT_FILE_NAME).write(result.toJSONString(), "UTF-8");
    }

    private JSONObject buildSkippedStatus() {
        JSONObject status = new JSONObject();
        status.put(EntityFields.TYPE, EntityTypes.LIST_NODE);
        status.put(EntityFields.ID, SKIPPED_NATIVE_STATUS_ID);
        status.put(EntityFields.LOGICAL_NAME, SKIPPED_NATIVE_STATUS_ID);
        status.put(EntityFields.NAME, SKIPPED_STATUS_NAME);
        return status;
    }

    private JSONObject buildRunManifestEntry(String runId, FilePath runFolder) {
        JSONObject runManifest = new JSONObject();
        runManifest.put(Manifest.RUN_ID, runId);
        runManifest.put(Manifest.RUN_FOLDER, runFolder.getRemote());
        runManifest.put(Manifest.RUN_STEPS_RESULT_FILE, RUN_STEPS_RESULT_FILE_NAME);
        return runManifest;
    }

    @Extension
    @Symbol("runFromMiAgent")
    public static final class DescriptorImpl extends BuildStepDescriptor<Builder> {

        @Override
        public boolean isApplicable(Class<? extends AbstractProject> jobType) {
            return true;
        }

        @Nonnull
        @Override
        public String getDisplayName() {
            return "Run Autonomous Tester (AuTe)";
        }
    }
}
