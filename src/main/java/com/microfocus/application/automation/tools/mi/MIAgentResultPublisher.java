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

import com.hp.octane.integrations.OctaneClient;
import com.hp.octane.integrations.OctaneConfiguration;
import com.hp.octane.integrations.OctaneSDK;
import com.hp.octane.integrations.dto.DTOFactory;
import com.hp.octane.integrations.dto.connectivity.HttpMethod;
import com.hp.octane.integrations.dto.connectivity.OctaneRequest;
import com.hp.octane.integrations.dto.connectivity.OctaneResponse;
import com.hp.octane.integrations.services.rest.OctaneRestClient;
import com.hp.octane.integrations.utils.SdkStringUtils;
import com.hp.octane.integrations.executor.TestToRunData;
import com.hp.octane.integrations.executor.TestsToRunConverter;
import com.microfocus.application.automation.tools.mi.MIAgentConstants.EntityFields;
import com.microfocus.application.automation.tools.mi.MIAgentConstants.EntityTypes;
import com.microfocus.application.automation.tools.mi.MIAgentConstants.Limits;
import com.microfocus.application.automation.tools.mi.MIAgentConstants.Manifest;
import com.microfocus.application.automation.tools.mi.MIAgentConstants.ResultFileTooLargeException;
import com.microfocus.application.automation.tools.octane.executor.UftConstants;
import hudson.Extension;
import hudson.FilePath;
import hudson.Launcher;
import hudson.model.AbstractProject;
import hudson.model.Result;
import hudson.model.Run;
import hudson.model.TaskListener;
import hudson.tasks.BuildStepDescriptor;
import hudson.tasks.BuildStepMonitor;
import hudson.tasks.Publisher;
import hudson.tasks.Recorder;
import jenkins.tasks.SimpleBuildStep;
import net.minidev.json.JSONArray;
import net.minidev.json.JSONObject;
import net.minidev.json.JSONValue;
import org.apache.commons.io.FilenameUtils;
import org.apache.commons.lang3.StringUtils;
import org.apache.http.HttpStatus;
import org.jenkinsci.Symbol;
import org.kohsuke.stapler.DataBoundConstructor;
import org.kohsuke.stapler.DataBoundSetter;

import javax.annotation.Nonnull;
import java.io.Serial;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.EOFException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.io.PrintStream;
import java.io.SequenceInputStream;
import java.io.Serializable;
import java.nio.charset.StandardCharsets;
import java.net.SocketException;
import java.net.URLEncoder;
import java.net.SocketTimeoutException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Matcher;

/**
 * Post-build publisher for MI Agent (Autonomous-Tester / AuTe) results.
 *
 * <p>Publishes the run status and per-step results back to Software Delivery Management, then
 * uploads screenshot artifacts as attachments.</p>
 */
public class MIAgentResultPublisher extends Recorder implements SimpleBuildStep, Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    // testsToRun parameter holding the Octane run id, used to report setup failures on each run.
    private static final String RUN_ID_PARAMETER = "runId";

    // Octane REST requests and responses.
    private static final String APP_JSON = "application/json";
    private static final Map<String, String> BASE_HEADERS = Map.of("accept", APP_JSON, OctaneRestClient.CLIENT_TYPE_HEADER, OctaneRestClient.CLIENT_TYPE_VALUE);
    private static final Map<String, String> JSON_HEADERS = headersWithContentType(APP_JSON);
    private static final String RETURN_RESPONSE_IMMEDIATELY_HEADER = "RETURN_RESPONSE_IMMEDIATELY";
    private static final String RETURN_RESPONSE_IMMEDIATELY_VALUE = "true";
    private static final String EXECUTION_RESULTS_METADATA_QUERY = "\"entity_name='%s';name='%s'\""
            .formatted(EntityTypes.RUN_MANUAL, EntityFields.EXECUTION_RESULTS);
    private static final String STACK_TRACE_FIELD = "stack_trace";

    // Bulk attachment upload; batches stay within the execution service defaults.
    private static final String ENTITY_PART_NAME = "entity";
    private static final String CONTENT_PART_NAME = "content";
    private static final byte[] CRLF_BYTES = "\r\n".getBytes(StandardCharsets.UTF_8);
    private static final int BULK_ATTACHMENTS_LIMIT = 50;
    static final long BULK_REQUEST_MAX_SIZE_BYTES = BULK_ATTACHMENTS_LIMIT * Limits.DEFAULT_MAX_ATTACHMENT_SIZE_BYTES;
    private static final long MULTIPART_PER_ATTACHMENT_OVERHEAD_BYTES = 512L;

    // Retries and log output.
    private static final int MAX_UPDATE_ATTEMPTS = 3;
    private static final long RETRY_DELAY_MS = 1000L;
    private static final int MAX_EXCEPTION_STACK_FRAMES = 7;
    private static final String WARN_PREFIX = "[WARN]";
    private static final String ERROR_PREFIX = "[ERROR]";

    private String configurationId;
    private String workspaceId;
    private boolean failBuildOnPublishError = true;
    private transient OctaneClientProvider octaneClientProvider;
    private transient OctaneRequestExecutor octaneRequestExecutor;

    @DataBoundConstructor
    public MIAgentResultPublisher() {
        initTransientCollaborators();
    }

    public String getConfigurationId() {
        return configurationId;
    }

    @DataBoundSetter
    public void setConfigurationId(String configurationId) {
        this.configurationId = configurationId;
    }

    @DataBoundSetter
    public void setWorkspaceId(String workspaceId) {
        this.workspaceId = workspaceId;
    }

    @DataBoundSetter
    public void setFailBuildOnPublishError(boolean failBuildOnPublishError) {
        this.failBuildOnPublishError = failBuildOnPublishError;
    }

    public boolean isFailBuildOnPublishError() {
        return failBuildOnPublishError;
    }

    void setOctaneClientProvider(OctaneClientProvider octaneClientProvider) {
        this.octaneClientProvider = octaneClientProvider != null ? octaneClientProvider : OctaneSDK::getClientByInstanceId;
    }

    void setOctaneRequestExecutor(OctaneRequestExecutor octaneRequestExecutor) {
        this.octaneRequestExecutor = octaneRequestExecutor != null
                ? octaneRequestExecutor
                : (client, request) -> client.getRestService().obtainOctaneRestClient().execute(request);
    }

    @Override
    public BuildStepMonitor getRequiredMonitorService() {
        return BuildStepMonitor.NONE;
    }

    @Override
    public void perform(@Nonnull Run<?, ?> run,
                        @Nonnull FilePath workspace,
                        @Nonnull Launcher launcher,
                        @Nonnull TaskListener listener) throws IOException, InterruptedException {

        PrintStream log = listener.getLogger();
        log.println("Autonomous-Tester result publisher started.");

        MIAgentPublishSummary summary = new MIAgentPublishSummary();
        FilePath resultRoot = MIAgentConstants.resultRoot(workspace);
        try {
            AuTeSetupFailure setupFailure = run.getAction(AuTeSetupFailure.class);
            if (setupFailure != null) {
                publishSetupFailure(run, listener, setupFailure.getReason(), summary, log);
                return;
            }

            if (!resultRoot.exists()) {
                summary.setStatus(MIAgentPublishSummary.Status.NO_RESULTS);
                summary.setMessage("Result folder '" + MIAgentConstants.RESULT_FOLDER + "' was not found under workspace.");
                return;
            }

            FilePath manifestPath = resultRoot.child(MIAgentConstants.MANIFEST_FILE_NAME);
            if (!manifestPath.exists()) {
                summary.setStatus(MIAgentPublishSummary.Status.NO_RESULTS);
                summary.setMessage("Manifest '" + MIAgentConstants.MANIFEST_FILE_NAME + "' not found under '" + MIAgentConstants.RESULT_FOLDER + "'.");
                return;
            }

            JSONObject manifest = readManifest(manifestPath);
            validateManifest(manifest);

            PublishContext ctx = createPublishContext();
            boolean executionResultsFieldDefined = isExecutionResultsFieldDefined(ctx, log);
            JSONArray runs = (JSONArray) manifest.get(Manifest.RUNS);
            List<String> failures = new ArrayList<>();
            int publishedSteps = 0;
            int totalSteps = 0;
            int consumedResultFiles = 1; // manifest.json

            for (Object item : runs) {
                if (!(item instanceof JSONObject runItem)) {
                    continue;
                }
                RunPublishData runData = parseRunPublishData(resultRoot, runItem, log);
                consumedResultFiles++; // per-run run_steps_result.json
                RunPublishResult runPublishResult = publishSingleRun(runData, ctx, executionResultsFieldDefined, log, failures);
                publishedSteps += runPublishResult.publishedSteps();
                totalSteps += runPublishResult.totalSteps();
            }

            summary.setTotalTests(totalSteps);
            summary.setPublishedFiles(consumedResultFiles);
            summary.setPublishedSteps(publishedSteps);
            if (failures.isEmpty()) {
                summary.setStatus(MIAgentPublishSummary.Status.PUBLISHED);
                summary.setMessage("Published %s Autonomous Tester run(s), %s step result(s).".formatted(runs.size(), publishedSteps));
            } else {
                handlePublishFailures(run, failures, summary);
            }
        } catch (MIAgentValidationException e) {
            summary.setStatus(MIAgentPublishSummary.Status.INVALID);
            summary.setMessage("Validation failed: " + e.getMessage());
            run.setResult(Result.FAILURE);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            summary.setStatus(MIAgentPublishSummary.Status.ERROR);
            summary.setMessage("Result publication interrupted.");
            throw e;
        } catch (Exception e) {
            summary.setStatus(MIAgentPublishSummary.Status.ERROR);
            summary.setMessage("Unexpected error: " + e.getMessage());
            log.println(ERROR_PREFIX + " " + summary.getMessage());
            log.println(ERROR_PREFIX + " " + formatExceptionDetails(e));
            run.setResult(failBuildOnPublishError ? Result.FAILURE : Result.UNSTABLE);
        } finally {
            run.addAction(new MIAgentPublishSummaryAction(summary));
            log.println(summary.getMessage());
        }
    }

    /**
     * A setup step (configuration copy, preflight, test conversion, runner setup) failed before any run was
     * executed, so no result files exist. The run IDs are still in the raw {@code testsToRun} parameter, which
     * is enough to mark every test run skipped and show why on its description.
     */
    private void publishSetupFailure(Run<?, ?> run,
                                     TaskListener listener,
                                     String reason,
                                     MIAgentPublishSummary summary,
                                     PrintStream log) throws IOException, InterruptedException, MIAgentValidationException {
        List<TestToRunData> tests = TestsToRunConverter.parse(
                run.getEnvironment(listener).get(UftConstants.TESTS_TO_RUN_PARAMETER_NAME));
        if (tests == null || tests.isEmpty()) {
            summary.setStatus(MIAgentPublishSummary.Status.NO_RESULTS);
            summary.setMessage("Build setup failed and no test runs were available to report it on: %s".formatted(reason));
            return;
        }

        PublishContext ctx = createPublishContext();
        List<String> failures = new ArrayList<>();
        int published = 0;
        for (TestToRunData test : tests) {
            String runId = test.getParameter(RUN_ID_PARAMETER);
            if (StringUtils.isBlank(runId)) {
                continue;
            }
            try {
                updateRunStatus(runId, MIAgentConstants.RUN_NATIVE_STATUS_PREFIX + "skipped", reason, null, null, ctx, log);
                published++;
            } catch (InterruptedException e) {
                throw e;
            } catch (Exception e) {
                String details = StringUtils.defaultIfBlank(e.getMessage(), e.getClass().getName());
                var failure = "Run %s status update failed: %s".formatted(runId, details);
                failures.add(failure);
                log.println("%s %s".formatted(WARN_PREFIX, failure));
            }
        }

        summary.setTotalTests(tests.size());
        if (failures.isEmpty()) {
            summary.setStatus(MIAgentPublishSummary.Status.PUBLISHED);
            summary.setMessage("Build setup failed; reported %s test run(s) as skipped: %s".formatted(published, reason));
        } else {
            handlePublishFailures(run, failures, summary);
        }
    }

    private JSONObject readManifest(FilePath manifest) throws IOException, InterruptedException, MIAgentValidationException {
        if (!manifest.exists()) {
            throw new MIAgentValidationException("Manifest '" + manifest.getRemote() + "' not found.");
        }
        Object parsed = JSONValue.parse(readResultFile(manifest));
        if (!(parsed instanceof JSONObject manifestObject)) {
            throw new MIAgentValidationException("Manifest must be a JSON object.");
        }
        return manifestObject;
    }

    private String readResultFile(FilePath file) throws IOException, InterruptedException, MIAgentValidationException {
        try {
            return MIAgentConstants.readResultFile(file);
        } catch (ResultFileTooLargeException e) {
            throw new MIAgentValidationException(e.getMessage());
        }
    }

    void validateManifest(JSONObject manifest) throws MIAgentValidationException {
        String schemaVersion = manifest.getAsString(Manifest.SCHEMA_VERSION);
        if (StringUtils.isBlank(schemaVersion) || !Manifest.SUPPORTED_SCHEMA_VERSIONS.contains(schemaVersion)) {
            throw new MIAgentValidationException("Unsupported manifest version: " + schemaVersion
                    + ". Supported: " + Manifest.SUPPORTED_SCHEMA_VERSIONS);
        }
        Object runsValue = manifest.get(Manifest.RUNS);
        if (!(runsValue instanceof JSONArray runs) || runs.isEmpty()) {
            throw new MIAgentValidationException("Manifest contains no runs.");
        }
    }

    private PublishContext createPublishContext() throws MIAgentValidationException {
        initTransientCollaborators();
        if (StringUtils.isBlank(configurationId)) {
            throw new MIAgentValidationException("Missing configurationId.");
        }
        if (StringUtils.isBlank(workspaceId)) {
            throw new MIAgentValidationException("Missing workspaceId.");
        }

        OctaneClient client = octaneClientProvider.getClientByInstanceId(configurationId);
        if (client == null) {
            throw new MIAgentValidationException("Octane client not found for configurationId=" + configurationId);
        }

        OctaneConfiguration conf = client.getConfigurationService().getConfiguration();
        if (conf == null || SdkStringUtils.isEmpty(conf.getUrl()) || SdkStringUtils.isEmpty(conf.getSharedSpace())) {
            throw new MIAgentValidationException("Invalid Octane configuration.");
        }

        return new PublishContext(client, conf.getUrl(), conf.getSharedSpace(), workspaceId,
                new AttachmentBudget(Limits.maxBuildAttachmentsSizeBytes()));
    }

    private RunPublishData parseRunPublishData(FilePath resultRoot, JSONObject runItem, PrintStream log) throws IOException, InterruptedException, MIAgentValidationException {
        String runId = runItem.getAsString(Manifest.RUN_ID);
        String runFolderPath = runItem.getAsString(Manifest.RUN_FOLDER);
        if (StringUtils.isBlank(runId) || StringUtils.isBlank(runFolderPath)) {
            throw new MIAgentValidationException("Manifest run entry is missing runId/runFolder.");
        }
        log.println("parseRunPublishData: runId=" + runId + ", runFolder=" + runFolderPath);

        FilePath runFolder = resolveRunFolder(resultRoot, runFolderPath, runId);
        FilePath resultFile = runFolder.child(MIAgentConstants.RUN_STEPS_RESULT_FILE_NAME);
        if (!resultFile.exists()) {
            throw new MIAgentValidationException("Missing run_steps_result.json for run " + runId);
        }

        Object parsedResult = JSONValue.parse(readResultFile(resultFile));
        if (!(parsedResult instanceof JSONObject runResult)) {
            throw new MIAgentValidationException("run_steps_result.json is not a JSON object for run " + runId);
        }

        return new RunPublishData(runId, runFolder, runResult);
    }

    private FilePath resolveRunFolder(FilePath resultRoot, String runFolderPath, String runId)
            throws IOException, InterruptedException, MIAgentValidationException {
        FilePath normalizedRoot = resultRoot.absolutize();
        FilePath runFolder = resultRoot.child(runFolderPath).absolutize();
        if (!isPathUnderRoot(normalizedRoot.getRemote(), runFolder.getRemote())) {
            throw new MIAgentValidationException("Run folder for run " + runId
                    + " points outside result root: " + runFolderPath);
        }
        return runFolder;
    }

    private boolean isPathUnderRoot(String rootPath, String candidatePath) {
        String normalizedRoot = normalizePathForComparison(rootPath);
        String normalizedCandidate = normalizePathForComparison(candidatePath);
        if (isWindowsStylePath(normalizedRoot) || isWindowsStylePath(normalizedCandidate)) {
            normalizedRoot = normalizedRoot.toLowerCase(Locale.ROOT);
            normalizedCandidate = normalizedCandidate.toLowerCase(Locale.ROOT);
        }
        return normalizedCandidate.equals(normalizedRoot)
                || normalizedCandidate.startsWith(normalizedRoot + "/");
    }

    private String normalizePathForComparison(String path) {
        String normalized = path.replace('\\', '/');
        while (normalized.endsWith("/")) {
            normalized = normalized.substring(0, normalized.length() - 1);
        }
        return normalized;
    }

    private boolean isWindowsStylePath(String path) {
        return path.length() > 1 && Character.isLetter(path.charAt(0)) && path.charAt(1) == ':';
    }

    private RunPublishResult publishSingleRun(RunPublishData runData,
                                              PublishContext ctx,
                                              boolean executionResultsFieldDefined,
                                              PrintStream log,
                                              List<String> failures) throws InterruptedException, IOException {
        JSONObject runResult = runData.runResult();
        String overallStatusId = toListNodeStatusId((JSONObject) runResult.get(EntityFields.NATIVE_STATUS));
        if (StringUtils.isBlank(overallStatusId)) {
            overallStatusId = MIAgentConstants.RUN_NATIVE_STATUS_PREFIX + "failed";
        }

        String runDescription = runResult.get(EntityFields.DESCRIPTION) == null ? null : String.valueOf(runResult.get(EntityFields.DESCRIPTION));
        Object executionResults = executionResultsFieldDefined
                ? runResult.get(EntityFields.EXECUTION_RESULTS)
                : null;
        Object duration = runResult.get(EntityFields.DURATION);

        try {
            updateRunStatus(runData.runId(), overallStatusId, runDescription, executionResults, duration, ctx, log);
        } catch (InterruptedException e) {
            throw e;
        } catch (Exception e) {
            String details = StringUtils.defaultIfBlank(e.getMessage(), e.getClass().getName());
            failures.add("Run " + runData.runId() + " status update failed: " + details);
            log.println(WARN_PREFIX + " Run " + runData.runId() + " status update failed: " + details);
            log.println(WARN_PREFIX + " " + formatExceptionDetails(e));
        }

        int publishedSteps = 0;
        int totalSteps = 0;
        JSONObject runSteps = (JSONObject) runResult.get(EntityFields.RUN_STEPS);
        JSONArray steps = runSteps == null ? null : (JSONArray) runSteps.get(EntityFields.DATA);
        if (steps != null) {
            for (Object item : steps) {
                if (!(item instanceof JSONObject step)) {
                    continue;
                }
                totalSteps++;
                String stepId = String.valueOf(step.get(EntityFields.ID));
                String stepStatusId = toListNodeStatusId((JSONObject) step.get(EntityFields.RESULT));
                if (StringUtils.isBlank(stepId) || StringUtils.isBlank(stepStatusId)) {
                    continue;
                }
                String actual = step.get(EntityFields.ACTUAL) == null ? null : String.valueOf(step.get(EntityFields.ACTUAL));
                try {
                    updateRunStep(stepId, stepStatusId, actual, ctx, log);
                    publishedSteps++;
                } catch (InterruptedException e) {
                    throw e;
                } catch (Exception e) {
                    String details = StringUtils.defaultIfBlank(e.getMessage(), e.getClass().getName());
                    failures.add("Run " + runData.runId() + " step " + stepId + " update failed: " + details);
                    log.println(WARN_PREFIX + " Run " + runData.runId() + " step " + stepId + " update failed: " + details);
                    log.println(WARN_PREFIX + " " + formatExceptionDetails(e));
                }
            }
        }

        uploadAttachments(runData, ctx, log, failures);
        log.println("Published run " + runData.runId() + " (steps " + publishedSteps + "/" + totalSteps + ").");
        return new RunPublishResult(publishedSteps, totalSteps);
    }

    private boolean isExecutionResultsFieldDefined(PublishContext ctx, PrintStream log) {
        String query = URLEncoder.encode(EXECUTION_RESULTS_METADATA_QUERY, StandardCharsets.UTF_8);
        String url = "%s/api/shared_spaces/%s/workspaces/%s/metadata/fields?query=%s"
                .formatted(ctx.baseUrl(), ctx.sharedSpaceId(), ctx.workspaceId(), query);

        try {
            OctaneRequest request = DTOFactory.getInstance()
                    .newDTO(OctaneRequest.class)
                    .setMethod(HttpMethod.GET)
                    .setHeaders(BASE_HEADERS)
                    .setUrl(url);
            OctaneResponse response = octaneRequestExecutor.execute(ctx.client(), request);
            assertSuccess(response, "Field metadata request failed");

            JSONObject metadata = (JSONObject) JSONValue.parse(response.getBody());
            JSONArray fields = metadata == null ? null : (JSONArray) metadata.get(EntityFields.DATA);
            if (fields != null && !fields.isEmpty()) {
                return true;
            }
            log.println("Field run_manual.execution_results is not defined in Octane; skipping execution results.");
        } catch (IOException | ClassCastException e) {
            log.println(WARN_PREFIX + " Could not check field run_manual.execution_results; skipping execution results: " + e.getMessage());
        }
        return false;
    }

    private void updateRunStatus(String runId, String statusId, String description, Object executionResults,
                                 Object duration, PublishContext ctx, PrintStream log) throws IOException, InterruptedException {
        JSONObject payload = new JSONObject();
        payload.put(EntityFields.NATIVE_STATUS, listNodeReference(statusId));
        if (StringUtils.isNotBlank(description)) {
            payload.put(EntityFields.DESCRIPTION, description);
        }
        if (executionResults != null) {
            payload.put(EntityFields.EXECUTION_RESULTS, executionResults);
        }
        if (duration != null) {
            payload.put(EntityFields.DURATION, duration);
        }

        log.println("updateRunStatus: statusId=" + statusId + (duration instanceof Number durationMillis
                ? ", duration=" + (durationMillis.doubleValue() / 1000.0) + " seconds"
                : duration != null ? ", duration=" + duration + " ms" : ""));
        String url = String.format("%s/api/shared_spaces/%s/workspaces/%s/runs/%s", ctx.baseUrl(), ctx.sharedSpaceId(), ctx.workspaceId(), runId);
        OctaneResponse response = executeJsonRequest(HttpMethod.PUT, url, payload.toJSONString(), ctx.client(), log);
        assertSuccess(response, "Update run status failed for run " + runId);
    }

    private void updateRunStep(String stepId, String statusId, String actual, PublishContext ctx, PrintStream log) throws IOException, InterruptedException {
        JSONObject payload = new JSONObject();
        payload.put(EntityFields.RESULT, listNodeReference(statusId));
        if (actual != null) {
            payload.put(EntityFields.ACTUAL, actual);
        }

        String url = String.format("%s/api/shared_spaces/%s/workspaces/%s/run_steps/%s", ctx.baseUrl(), ctx.sharedSpaceId(), ctx.workspaceId(), stepId);
        OctaneResponse response = executeJsonRequest(HttpMethod.PUT, url, payload.toJSONString(), ctx.client(), log);
        assertSuccess(response, "Update run step failed for step " + stepId);
    }

    private static JSONObject listNodeReference(String statusId) {
        JSONObject status = new JSONObject();
        status.put(EntityFields.TYPE, EntityTypes.LIST_NODE);
        status.put(EntityFields.ID, statusId);
        return status;
    }

    private void uploadAttachments(RunPublishData runData, PublishContext ctx, PrintStream log, List<String> failures)
            throws InterruptedException, IOException {
        FilePath images = runData.runFolder().child(MIAgentConstants.IMAGES_FOLDER);
        if (!images.exists()) {
            return;
        }

        // Capped so one screenshot always fits a single bulk request, even when the property is raised.
        long maxAttachmentSize = Math.min(Limits.maxAttachmentSizeBytes(),
                BULK_REQUEST_MAX_SIZE_BYTES - MULTIPART_PER_ATTACHMENT_OVERHEAD_BYTES);
        List<AttachmentUploadData> attachmentUploads = new ArrayList<>();
        int skippedOverBuildLimit = 0;
        for (FilePath shot : images.list(MIAgentConstants.SCREENSHOT_GLOB)) {
            String name = shot.getName();
            Matcher m = MIAgentConstants.SCREENSHOT_FILE_NAME.matcher(name);
            if (!m.find()) {
                continue;
            }
            long size = shot.length();
            if (size > maxAttachmentSize) {
                log.println("%s Run %s: skipping attachment %s (%s bytes); the per-file limit is %s bytes (system property %s)."
                        .formatted(WARN_PREFIX, runData.runId(), name, size, maxAttachmentSize, Limits.MAX_ATTACHMENT_SIZE_PROPERTY));
                continue;
            }
            if (!ctx.attachmentBudget().tryReserve(size)) {
                skippedOverBuildLimit++;
                continue;
            }
            attachmentUploads.add(new AttachmentUploadData(shot, name, size, EntityFields.OWNER_RUN_STEP, EntityTypes.RUN_STEP, m.group("stepId")));
        }
        if (skippedOverBuildLimit > 0) {
            log.println("%s Run %s: skipping %s attachment(s); the build reached its %s byte attachment limit (system property %s)."
                    .formatted(WARN_PREFIX, runData.runId(), skippedOverBuildLimit, ctx.attachmentBudget().limitBytes(),
                            Limits.MAX_BUILD_ATTACHMENTS_SIZE_PROPERTY));
        }

        if (attachmentUploads.isEmpty()) {
            return;
        }

        List<List<AttachmentUploadData>> batches = createAttachmentBatches(attachmentUploads);
        log.println("Uploading " + attachmentUploads.size() + " attachment(s) in " + batches.size() + " bulk chunk(s) ...");
        for (int i = 0; i < batches.size(); i++) {
            List<AttachmentUploadData> batch = batches.get(i);
            try {
                uploadAttachmentsBulk(ctx, batch);
            } catch (IOException e) {
                String details = summarizeExceptionMessage(e.getMessage());
                String batchFiles = describeAttachmentFiles(batch);
                log.println(WARN_PREFIX + " Bulk attachment upload failed for run " + runData.runId()
                        + " (chunk " + (i + 1) + "/" + batches.size() + ", files: " + batchFiles + "): " + details);
                log.println(WARN_PREFIX + " " + formatExceptionDetails(e));
                failures.add("Run " + runData.runId() + " attachment bulk upload failed (chunk "
                        + (i + 1) + "/" + batches.size() + ", files: " + batchFiles + "): " + details);
            }
        }
    }

    private String describeAttachmentFiles(List<AttachmentUploadData> uploads) {
        if (uploads == null || uploads.isEmpty()) {
            return "<none>";
        }
        StringBuilder builder = new StringBuilder();
        for (int i = 0; i < uploads.size(); i++) {
            if (i > 0) {
                builder.append(", ");
            }
            builder.append(uploads.get(i).fileName());
        }
        return builder.toString();
    }

    private List<List<AttachmentUploadData>> createAttachmentBatches(List<AttachmentUploadData> uploads) {
        List<List<AttachmentUploadData>> batches = new ArrayList<>();
        List<AttachmentUploadData> currentBatch = new ArrayList<>();
        long currentBatchSize = 0L;

        for (AttachmentUploadData upload : uploads) {
            long estimatedPartSize = upload.size() + MULTIPART_PER_ATTACHMENT_OVERHEAD_BYTES;

            if (!currentBatch.isEmpty()
                    && (currentBatch.size() >= BULK_ATTACHMENTS_LIMIT
                    || currentBatchSize + estimatedPartSize > BULK_REQUEST_MAX_SIZE_BYTES)) {
                batches.add(currentBatch);
                currentBatch = new ArrayList<>();
                currentBatchSize = 0L;
            }

            currentBatch.add(upload);
            currentBatchSize += estimatedPartSize;
        }

        if (!currentBatch.isEmpty()) {
            batches.add(currentBatch);
        }

        return batches;
    }

    private void uploadAttachmentsBulk(PublishContext ctx, List<AttachmentUploadData> uploads) throws IOException {
        String boundary = "----MIAgentBoundary" + UUID.randomUUID();
        String url = String.format("%s/api/shared_spaces/%s/workspaces/%s/attachments/bulk", ctx.baseUrl(), ctx.sharedSpaceId(), ctx.workspaceId());
        Map<String, String> headers = headersWithContentType("multipart/form-data; boundary=" + boundary);
        headers.put(RETURN_RESPONSE_IMMEDIATELY_HEADER, RETURN_RESPONSE_IMMEDIATELY_VALUE);
        // The SDK copies the body into memory once so it can resend it after re-authentication;
        // a lazy body avoids a second copy here and opens one screenshot at a time.
        try (InputStream body = bulkMultipartBody(boundary, uploads)) {
            OctaneRequest request = buildOctaneRequest(
                    HttpMethod.POST,
                    url,
                    headers,
                    body);
            OctaneResponse response = octaneRequestExecutor.execute(ctx.client(), request);
            assertSuccess(response, "Bulk attachment upload failed");
        }
    }

    private InputStream bulkMultipartBody(String boundary, List<AttachmentUploadData> uploads) {
        List<InputStream> parts = new ArrayList<>();
        for (AttachmentUploadData upload : uploads) {
            String entityJson = buildAttachmentEntityJson(upload.fileName(), upload.ownerField(), upload.ownerType(), upload.ownerId());
            String mime = resolveMime(upload.fileName());
            parts.add(new ByteArrayInputStream(createFormField(ENTITY_PART_NAME, "blob", APP_JSON, entityJson, boundary)));
            parts.add(new ByteArrayInputStream(createFilePart(CONTENT_PART_NAME, upload.fileName(), mime, boundary)));
            parts.add(new LazyFileInputStream(upload.file()));
            parts.add(new ByteArrayInputStream(CRLF_BYTES));
        }
        parts.add(new ByteArrayInputStream(("--" + boundary + "--").getBytes(StandardCharsets.UTF_8)));
        parts.add(new ByteArrayInputStream(CRLF_BYTES));
        return new SequenceInputStream(Collections.enumeration(parts));
    }

    private String buildAttachmentEntityJson(String fileName, String ownerField, String ownerType, String ownerId) {
        JSONObject entity = new JSONObject();
        entity.put(EntityFields.NAME, fileName);
        JSONObject owner = new JSONObject();
        owner.put(EntityFields.TYPE, ownerType);
        owner.put(EntityFields.ID, ownerId);
        entity.put(ownerField, owner);
        return entity.toJSONString();
    }

    private byte[] createFormField(String name, String filename, String contentType, String value, String boundary) {
        String part = "--" + boundary + "\r\n"
                + "Content-Disposition: form-data; name=\"" + name + "\"; filename=\"" + filename + "\"\r\n"
                + "Content-Type: " + contentType + "\r\n\r\n"
                + value + "\r\n";
        return part.getBytes(StandardCharsets.UTF_8);
    }

    private byte[] createFilePart(String name, String filename, String contentType, String boundary) {
        String partHeader = "--" + boundary + "\r\n"
                + "Content-Disposition: form-data; name=\"" + name + "\"; filename=\"" + filename + "\"\r\n"
                + "Content-Type: " + contentType + "\r\n\r\n";
        return partHeader.getBytes(StandardCharsets.UTF_8);
    }

    private String resolveMime(String fileName) {
        String ext = FilenameUtils.getExtension(fileName);
        return switch (ext.toLowerCase(Locale.ROOT)) {
            case "jpg", "jpeg" -> "image/jpeg";
            case "png" -> "image/png";
            case "gif" -> "image/gif";
            case "mp4" -> "video/mp4";
            default -> "application/octet-stream";
        };
    }

    private static Map<String, String> headersWithContentType(String contentType) {
        Map<String, String> headers = new LinkedHashMap<>(BASE_HEADERS);
        headers.put("Content-Type", contentType);
        return headers;
    }

    private OctaneResponse executeJsonRequest(HttpMethod method, String url, String jsonBody, OctaneClient client, PrintStream log) throws IOException, InterruptedException {
        initTransientCollaborators();
        for (int attempt = 1; attempt <= MAX_UPDATE_ATTEMPTS; attempt++) {
            if (Thread.currentThread().isInterrupted()) {
                throw new InterruptedException("Result publication interrupted.");
            }
            try {
                OctaneRequest request = buildOctaneRequest(method, url, JSON_HEADERS, jsonBody);
                return octaneRequestExecutor.execute(client, request);
            } catch (IOException e) {
                if (method != HttpMethod.PUT || !isTransientConnectionFailure(e) || attempt == MAX_UPDATE_ATTEMPTS) {
                    throw e;
                }
                log.println("%s %s %s failed: %s; retrying in %d ms."
                    .formatted(WARN_PREFIX, method, url, e.getMessage(), RETRY_DELAY_MS));
                waitBeforeRetry(RETRY_DELAY_MS);
            }
        }
        throw new IOException("Result update retry attempts exhausted.");
    }

    void waitBeforeRetry(long delayMs) throws InterruptedException {
        Thread.sleep(delayMs);
    }

    private boolean isTransientConnectionFailure(IOException exception) {
        return exception instanceof SocketException
                || exception instanceof SocketTimeoutException
                || exception instanceof EOFException
                || exception instanceof org.apache.http.NoHttpResponseException
                || exception instanceof org.apache.http.conn.ConnectTimeoutException;
    }

    private OctaneRequest buildOctaneRequest(HttpMethod method, String url, Map<String, String> headers, String body) {
        return DTOFactory.getInstance()
                .newDTO(OctaneRequest.class)
                .setMethod(method)
                .setHeaders(headers)
                .setUrl(url)
                .setBody(body);
    }

    private OctaneRequest buildOctaneRequest(HttpMethod method, String url, Map<String, String> headers, InputStream body) {
        return DTOFactory.getInstance()
                .newDTO(OctaneRequest.class)
                .setMethod(method)
                .setHeaders(headers)
                .setUrl(url)
                .setBody(body);
    }

    private void assertSuccess(OctaneResponse response, String message) throws IOException {
        if (response == null) {
            throw new IOException(message + ": empty response");
        }
        if (response.getStatus() >= HttpStatus.SC_OK && response.getStatus() < HttpStatus.SC_MULTIPLE_CHOICES) {
            return;
        }
        throw new IOException(message + ". HTTP " + response.getStatus() + ", body: " + summarizeResponseBody(response.getBody()));
    }

    private String toListNodeStatusId(JSONObject statusObject) {
        if (statusObject != null) {
            String id = firstNonBlank(statusObject.getAsString(EntityFields.ID), statusObject.getAsString(EntityFields.LOGICAL_NAME));
            if (StringUtils.isNotBlank(id) && id.startsWith(MIAgentConstants.LIST_NODE_ID_PREFIX)) {
                return id;
            }
            String byName = mapStatusName(statusObject.getAsString(EntityFields.NAME));
            if (StringUtils.isNotBlank(byName)) {
                return byName;
            }
        }
        return null;
    }

    private String mapStatusName(String raw) {
        if (StringUtils.isBlank(raw)) {
            return null;
        }
        String s = raw.trim().toLowerCase(Locale.ROOT).replace("-", "").replace("_", "").replace(" ", "");
        String suffix = switch (s) {
            case "passed", "pass", "success" -> "passed";
            case "failed", "fail", "failure" -> "failed";
            case "skipped", "skip" -> "skipped";
            case "notcompleted" -> "not_completed";
            case "needsattention" -> "needs_attention";
            default -> null;
        };
        return suffix == null ? null : MIAgentConstants.RUN_NATIVE_STATUS_PREFIX + suffix;
    }

    private String firstNonBlank(String... values) {
        for (String value : values) {
            if (StringUtils.isNotBlank(value)) {
                return value;
            }
        }
        return null;
    }

    private String formatExceptionDetails(Throwable t) {
        if (t == null) {
            return "null exception";
        }
        StringBuilder details = new StringBuilder();
        details.append(t.getClass().getName()).append(": ").append(summarizeExceptionMessage(t.getMessage()));

        StackTraceElement[] stack = t.getStackTrace();
        if (stack != null && stack.length > 0) {
            String nl = System.lineSeparator();
            int framesToPrint = Math.min(MAX_EXCEPTION_STACK_FRAMES, stack.length);
            details.append("; stack:");
            for (int i = 0; i < framesToPrint; i++) {
                details.append(nl).append("\tat ").append(stack[i]);
            }
            if (stack.length > framesToPrint) {
                details.append(nl).append("\t... (").append(stack.length - framesToPrint).append(" more)");
            }
        }

        Throwable cause = t.getCause();
        if (cause != null) {
            details.append(System.lineSeparator())
                    .append("caused by: ")
                    .append(cause.getClass().getName())
                    .append(": ")
                    .append(summarizeExceptionMessage(cause.getMessage()));
        }
        return details.toString();
    }

    private String summarizeExceptionMessage(String message) {
        if (StringUtils.isBlank(message)) {
            return message;
        }
        return truncateServerStackTraceField(message);
    }

    private String summarizeResponseBody(String body) {
        if (StringUtils.isBlank(body)) {
            return body;
        }
        return truncateServerStackTraceField(body);
    }

    private String truncateServerStackTraceField(String text) {
        if (StringUtils.isBlank(text)) {
            return text;
        }
        Object parsed = JSONValue.parse(text);
        if (parsed instanceof JSONObject obj && obj.containsKey(STACK_TRACE_FIELD)) {
            JSONObject copy = new JSONObject();
            copy.putAll(obj);
            Object stackTraceObj = obj.get(STACK_TRACE_FIELD);
            if (stackTraceObj instanceof String stackTrace) {
                copy.put(STACK_TRACE_FIELD, truncateByLines(stackTrace, MAX_EXCEPTION_STACK_FRAMES));
            }
            return copy.toJSONString();
        }
        return text;
    }

    private String truncateByLines(String text, int maxLines) {
        if (StringUtils.isBlank(text) || maxLines <= 0) {
            return text;
        }
        String normalized = text.replace("\r\n", "\n").replace('\r', '\n');
        String[] lines = normalized.split("\n");
        if (lines.length <= maxLines) {
            return text;
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < maxLines; i++) {
            if (i > 0) {
                sb.append('\n');
            }
            sb.append(lines[i]);
        }
        sb.append('\n').append("... (").append(lines.length - maxLines).append(" more lines)");
        return sb.toString();
    }

    void handlePublishFailures(Run<?, ?> run, List<String> failures, MIAgentPublishSummary summary) {
        summary.setStatus(MIAgentPublishSummary.Status.PARTIAL_FAILURE);
        summary.setFailures(failures);
        summary.setMessage("Publish completed with " + failures.size() + " failure(s).");
        run.setResult(failBuildOnPublishError ? Result.FAILURE : Result.UNSTABLE);
    }

    public static class MIAgentValidationException extends Exception {
        @Serial
        private static final long serialVersionUID = 1L;
        public MIAgentValidationException(String message) { super(message); }
    }

    public static class MIAgentPublishSummary implements Serializable {
        @Serial
        private static final long serialVersionUID = 1L;

        public enum Status { PUBLISHED, PARTIAL_FAILURE, NO_RESULTS, INVALID, ERROR }

        private Status status = Status.NO_RESULTS;
        private String message = "";
        private int totalTests;
        private int publishedFiles;
        private int publishedSteps;
        private List<String> failures = new ArrayList<>();

        public Status getStatus() { return status; }
        public void setStatus(Status status) { this.status = status; }
        public String getMessage() { return message; }
        public void setMessage(String message) { this.message = message; }
        public int getTotalTests() { return totalTests; }
        public void setTotalTests(int totalTests) { this.totalTests = totalTests; }
        public int getPublishedFiles() { return publishedFiles; }
        public void setPublishedFiles(int publishedFiles) { this.publishedFiles = publishedFiles; }
        public int getPublishedSteps() { return publishedSteps; }
        public void setPublishedSteps(int publishedSteps) { this.publishedSteps = publishedSteps; }
        public List<String> getFailures() { return failures; }
        public void setFailures(List<String> failures) { this.failures = new ArrayList<>(failures); }
    }

    public static class MIAgentPublishSummaryAction extends hudson.model.InvisibleAction implements Serializable {
        @Serial
        private static final long serialVersionUID = 1L;
        private final MIAgentPublishSummary summary;
        public MIAgentPublishSummaryAction(MIAgentPublishSummary summary) { this.summary = summary; }
        public MIAgentPublishSummary getSummary() { return summary; }
    }

    @Extension
    @Symbol("miAgentPublisher")
    public static final class DescriptorImpl extends BuildStepDescriptor<Publisher> {

        @Override
        public boolean isApplicable(Class<? extends AbstractProject> jobType) {
            return true;
        }

        @Nonnull
        @Override
        public String getDisplayName() {
            return "Publish Autonomous Tester (AuTe) results to Software Delivery Management";
        }
    }

    private void initTransientCollaborators() {
        if (octaneClientProvider == null) {
            octaneClientProvider = OctaneSDK::getClientByInstanceId;
        }
        if (octaneRequestExecutor == null) {
            octaneRequestExecutor = (client, request) -> client.getRestService().obtainOctaneRestClient().execute(request);
        }
    }

    @Serial
    private Object readResolve() {
        initTransientCollaborators();
        return this;
    }

    interface OctaneClientProvider {
        OctaneClient getClientByInstanceId(String instanceId);
    }

    interface OctaneRequestExecutor {
        OctaneResponse execute(OctaneClient client, OctaneRequest request) throws IOException;
    }

    private record PublishContext(OctaneClient client, String baseUrl, String sharedSpaceId, String workspaceId,
                                  AttachmentBudget attachmentBudget) {}

    private record RunPublishData(String runId, FilePath runFolder, JSONObject runResult) {}

    private record RunPublishResult(int publishedSteps, int totalSteps) {}

    private record AttachmentUploadData(FilePath file, String fileName, long size, String ownerField, String ownerType, String ownerId) {}

    /** Screenshot bytes one build may still upload; shared by all runs of a publish. */
    private static final class AttachmentBudget {
        private final long limitBytes;
        private long remainingBytes;

        AttachmentBudget(long limitBytes) {
            this.limitBytes = limitBytes;
            this.remainingBytes = limitBytes;
        }

        long limitBytes() {
            return limitBytes;
        }

        boolean tryReserve(long bytes) {
            if (bytes > remainingBytes) {
                return false;
            }
            remainingBytes -= bytes;
            return true;
        }
    }

    /** Opens the file on first read so a multipart body holds at most one open screenshot. */
    private static final class LazyFileInputStream extends InputStream {
        private final FilePath file;
        private InputStream delegate;

        LazyFileInputStream(FilePath file) {
            this.file = file;
        }

        private InputStream delegate() throws IOException {
            if (delegate == null) {
                try {
                    delegate = file.read();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    InterruptedIOException interrupted = new InterruptedIOException("Interrupted while opening " + file.getRemote());
                    interrupted.initCause(e);
                    throw interrupted;
                }
            }
            return delegate;
        }

        @Override
        public int read() throws IOException {
            return delegate().read();
        }

        @Override
        public int read(@Nonnull byte[] b, int off, int len) throws IOException {
            return delegate().read(b, off, len);
        }

        @Override
        public void close() throws IOException {
            if (delegate != null) {
                delegate.close();
            }
        }
    }
}
