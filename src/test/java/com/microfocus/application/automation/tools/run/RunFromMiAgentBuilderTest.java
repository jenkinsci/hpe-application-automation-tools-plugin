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

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.hp.octane.integrations.executor.TestsToRunConverter;
import com.microfocus.application.automation.tools.mi.AuTeSetupFailure;
import com.microfocus.application.automation.tools.mi.MIAgentConstants;
import com.microfocus.application.automation.tools.mi.MIAgentBuildAction;
import hudson.AbortException;
import hudson.EnvVars;
import hudson.FilePath;
import hudson.Launcher;
import hudson.model.Action;
import hudson.model.FreeStyleBuild;
import hudson.model.Run;
import hudson.model.TaskListener;
import net.minidev.json.JSONArray;
import net.minidev.json.JSONObject;
import org.junit.Rule;
import org.junit.Test;
import org.junit.Before;
import org.junit.After;
import org.junit.rules.TemporaryFolder;
import org.mockito.ArgumentCaptor;

import java.io.File;
import java.io.IOException;
import java.io.PrintStream;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;
import static org.mockito.Mockito.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

public class RunFromMiAgentBuilderTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    @Rule
    public TemporaryFolder tempFolder = new TemporaryFolder();

    private String originalAuteHome;

    @Before
    public void clearAuteHome() {
        originalAuteHome = EnvVars.masterEnvVars.remove(MIAgentConstants.AUTE_HOME_ENV_VAR);
    }

    @After
    public void restoreAuteHome() {
        if (originalAuteHome == null) {
            EnvVars.masterEnvVars.remove(MIAgentConstants.AUTE_HOME_ENV_VAR);
        } else {
            EnvVars.masterEnvVars.put(MIAgentConstants.AUTE_HOME_ENV_VAR, originalAuteHome);
        }
    }

    @Test
    public void perform_emptyConvertedPayload_addsMiActionAndSkips() throws Exception {
        Run<?, ?> build = mockBuild(null, null);
        TaskListener listener = mockListener();

        RunFromMiAgentBuilder builder = new RunFromMiAgentBuilder();
        builder.setExecutorId("1001");
        builder.setExecutorLogicalName("exec-logical");
        builder.setConfigurationId("2001");
        builder.setWorkspaceId("1001");
        builder.perform(build, new FilePath(tempFolder.getRoot()), mock(Launcher.class), listener);

        ArgumentCaptor<Action> actionCaptor = ArgumentCaptor.forClass(Action.class);
        verify(build).addAction(actionCaptor.capture());
        assertTrue(actionCaptor.getValue() instanceof MIAgentBuildAction);
        MIAgentBuildAction action = (MIAgentBuildAction) actionCaptor.getValue();
        assertEquals("1001", action.getExecutorId());
        assertEquals("exec-logical", action.getExecutorLogicalName());
        assertEquals("2001", action.getConfigurationId());
        assertEquals("1001", action.getWorkspaceId());
        verify(build, never()).setResult(any());
        assertTrue(!new File(tempFolder.getRoot(), MIAgentConstants.RESULT_FOLDER).exists());
    }

    @Test
    public void perform_invalidConvertedPayload_recordsSetupFailureAndAborts() throws Exception {
        Run<?, ?> build = mockBuild("[]", null);
        TaskListener listener = mockListener();

        RunFromMiAgentBuilder builder = new RunFromMiAgentBuilder();
        try {
            builder.perform(build, new FilePath(tempFolder.getRoot()), mock(Launcher.class), listener);
            fail("Expected AbortException for a malformed converted payload");
        } catch (AbortException e) {
            ArgumentCaptor<Action> actionCaptor = ArgumentCaptor.forClass(Action.class);
            verify(build, times(2)).addAction(actionCaptor.capture());
            AuTeSetupFailure failure = (AuTeSetupFailure) actionCaptor.getAllValues().get(1);
            assertEquals(e.getMessage(), failure.getReason());
        }
    }

    @Test
    public void perform_payloadWithoutValidRunIds_writesEmptyManifest() throws Exception {
        String converted = "{\"data\":[{\"name\":\"first\"},{\"id\":null},{\"id\":\"  \"}]}";
        Run<?, ?> build = mockBuild(converted, null);
        TaskListener listener = mockListener();

        RunFromMiAgentBuilder builder = new RunFromMiAgentBuilder();
        builder.setExecutorId("1002");
        builder.setExecutorLogicalName("mi-agent-executor");
        builder.setConfigurationId("2002");
        builder.setWorkspaceId("2001");
        Files.writeString(new File(tempFolder.getRoot(), "default-configuration.json").toPath(), "{\"LLM_MODELS\":{}}");

        builder.perform(build, new FilePath(tempFolder.getRoot()), mock(Launcher.class), listener);

        File manifestFile = new File(tempFolder.getRoot(),
                MIAgentConstants.RESULT_FOLDER + "\\" + MIAgentConstants.MANIFEST_FILE_NAME);
        assertTrue(manifestFile.exists());

        JsonNode manifest = MAPPER.readTree(Files.readString(manifestFile.toPath(), StandardCharsets.UTF_8));
        assertEquals("1.0", manifest.path("schemaVersion").asText());
        assertEquals(0, manifest.path("totalRuns").asInt());
        assertEquals(0, manifest.path("failedRuns").asInt());
        assertEquals("1002", manifest.path("executorId").asText());
        assertEquals("mi-agent-executor", manifest.path("executorLogicalName").asText());
        assertEquals("2002", manifest.path("configurationId").asText());
        assertEquals("2001", manifest.path("workspaceId").asText());
        verify(build, never()).setResult(any());
    }

    @Test
    public void perform_existingMiAction_doesNotAddDuplicateAction() throws Exception {
        MIAgentBuildAction existingAction = new MIAgentBuildAction("1003", "logical", "2003", "3003");
        Run<?, ?> build = mockBuild(null, existingAction);
        TaskListener listener = mockListener();

        RunFromMiAgentBuilder builder = new RunFromMiAgentBuilder();
        builder.perform(build, new FilePath(tempFolder.getRoot()), mock(Launcher.class), listener);

        verify(build, never()).addAction(any());
    }

    @Test
    public void synthesizeSkippedResult_marksStepsSkippedAndCarriesErrorInRunDescription() throws Exception {
        RunFromMiAgentBuilder builder = new RunFromMiAgentBuilder();

        FilePath runFolder = new FilePath(new File(tempFolder.getRoot(), "mi-agent-results\\1042"));
        runFolder.mkdirs();

        JSONObject runStepsInput = new JSONObject();
        runStepsInput.put("id", "1042");
        JSONObject runSteps = new JSONObject();
        JSONArray data = new JSONArray();
        JSONObject s1 = new JSONObject();
        s1.put("id", "s1");
        data.add(s1);
        JSONObject s2 = new JSONObject();
        s2.put("id", "s2");
        data.add(s2);
        runSteps.put("data", data);
        runStepsInput.put("run_steps", runSteps);

        Method synthesizeMethod = RunFromMiAgentBuilder.class.getDeclaredMethod(
                "synthesizeSkippedResult", FilePath.class, JSONObject.class, String.class);
        synthesizeMethod.setAccessible(true);
        synthesizeMethod.invoke(builder, runFolder, runStepsInput, "runner failed");

        File resultFile = new File(runFolder.child("run_steps_result.json").getRemote());
        assertTrue(resultFile.exists());

        JsonNode json = MAPPER.readTree(Files.readString(resultFile.toPath(), StandardCharsets.UTF_8));
        assertEquals("1042", json.path("id").asText());
        assertEquals("list_node.run_native_status.skipped", json.path("native_status").path("id").asText());
        assertEquals("runner failed", json.path("description").asText());
        assertEquals(2, json.path("run_steps").path("data").size());
        assertEquals("s1", json.path("run_steps").path("data").get(0).path("id").asText());
        assertEquals("list_node.run_native_status.skipped",
                json.path("run_steps").path("data").get(0).path("result").path("id").asText());
        assertEquals("This run step was skipped", json.path("run_steps").path("data").get(1).path("actual").asText());
    }

    @Test
    public void synthesizeSkippedResult_malformedRunSteps_stillWritesSkippedRun() throws Exception {
        RunFromMiAgentBuilder builder = new RunFromMiAgentBuilder();
        FilePath runFolder = new FilePath(new File(tempFolder.getRoot(), "mi-agent-results\\1043"));
        runFolder.mkdirs();

        JSONObject runStepsInput = new JSONObject();
        runStepsInput.put("id", "1043");
        runStepsInput.put("run_steps", "not-an-object");

        Method synthesizeMethod = RunFromMiAgentBuilder.class.getDeclaredMethod(
                "synthesizeSkippedResult", FilePath.class, JSONObject.class, String.class);
        synthesizeMethod.setAccessible(true);
        synthesizeMethod.invoke(builder, runFolder, runStepsInput, "credentials missing");

        JsonNode json = MAPPER.readTree(Files.readString(
                new File(runFolder.child("run_steps_result.json").getRemote()).toPath(), StandardCharsets.UTF_8));
        assertEquals("list_node.run_native_status.skipped", json.path("native_status").path("id").asText());
        assertEquals("credentials missing", json.path("description").asText());
        assertEquals(0, json.path("run_steps").path("data").size());
    }

    @Test
    public void buildRunManifestEntry_locatesRunWithoutFabricatingProcessState() throws Exception {
        RunFromMiAgentBuilder builder = new RunFromMiAgentBuilder();
        FilePath runFolder = new FilePath(new File(tempFolder.getRoot(), "mi-agent-results\\2042"));

        Method buildEntry = RunFromMiAgentBuilder.class.getDeclaredMethod(
                "buildRunManifestEntry", String.class, FilePath.class);
        buildEntry.setAccessible(true);
        JSONObject entry = (JSONObject) buildEntry.invoke(builder, "2042", runFolder);

        assertEquals("2042", entry.get("runId"));
        assertEquals(runFolder.getRemote(), entry.get("runFolder"));
        assertEquals("run_steps_result.json", entry.get("runStepsResultFile"));
        // The exit code never reaches the result contract in ai-executor, so it must not be invented here
        // for runs where mi-agent was never launched.
        assertNull(entry.get("exitCode"));
        assertNull(entry.get("hasResult"));
    }

    @Test
    public void resolveRunnerExecutable_usesInstallerLocationWithSpaces() throws Exception {
        RunFromMiAgentBuilder builder = new RunFromMiAgentBuilder();
        File installation = tempFolder.newFolder("Autonomous Tester");
        File agentFolder = new File(installation, "mi-agent");
        assertTrue(agentFolder.mkdir());
        File miAgentExe = new File(agentFolder, "mi-agent.exe");
        assertTrue(miAgentExe.createNewFile());
        EnvVars.masterEnvVars.put(MIAgentConstants.AUTE_HOME_ENV_VAR, installation.getAbsolutePath());
        File runnerWorkspace = tempFolder.newFolder("unrelated-workspace");

        Method resolveMethod = RunFromMiAgentBuilder.class.getDeclaredMethod("resolveRunnerExecutable", FilePath.class);
        resolveMethod.setAccessible(true);

        FilePath resolved = (FilePath) resolveMethod.invoke(builder, new FilePath(runnerWorkspace));
        assertNotNull(resolved);
        assertEquals(miAgentExe.getAbsolutePath(), resolved.getRemote());
    }

    @Test
    public void resolveRunnerExecutable_missingVariableDoesNotFallBackToWorkspace() throws Exception {
        File sharedWorkspace = tempFolder.newFolder("shared-workspace");
        File runnerWorkspace = new File(sharedWorkspace, "runner-2");
        assertTrue(runnerWorkspace.mkdir());
        assertTrue(new File(sharedWorkspace, "mi-agent.exe").createNewFile());
        assertTrue(new File(runnerWorkspace, "mi-agent.exe").createNewFile());
        assertResolutionFailure(runnerWorkspace, "UFT_AUTE_HOME is not set");
    }

    @Test
    public void resolveRunnerExecutable_blankVariableFails() throws Exception {
        EnvVars.masterEnvVars.put(MIAgentConstants.AUTE_HOME_ENV_VAR, "   ");
        assertResolutionFailure(tempFolder.getRoot(), "UFT_AUTE_HOME is not set");
    }

    @Test
    public void resolveRunnerExecutable_missingInstalledExeDoesNotFallBackToWorkspace() throws Exception {
        File installation = tempFolder.newFolder("installation");
        EnvVars.masterEnvVars.put(MIAgentConstants.AUTE_HOME_ENV_VAR, installation.getAbsolutePath());
        File workspace = tempFolder.newFolder("workspace");
        assertTrue(new File(tempFolder.getRoot(), "mi-agent.exe").createNewFile());
        assertTrue(new File(workspace, "mi-agent.exe").createNewFile());
        File expected = new File(new File(installation, "mi-agent"), "mi-agent.exe");
        assertResolutionFailure(workspace, "mi-agent.exe not found at installer location: " + expected.getAbsolutePath());
    }

    @Test
    public void resolveRunnerExecutable_rejectsDirectory() throws Exception {
        File installation = tempFolder.newFolder("installation");
        EnvVars.masterEnvVars.put(MIAgentConstants.AUTE_HOME_ENV_VAR, installation.getAbsolutePath());
        File executableDirectory = new File(new File(installation, "mi-agent"), "mi-agent.exe");
        assertTrue(executableDirectory.mkdirs());
        assertResolutionFailure(tempFolder.getRoot(), executableDirectory.getAbsolutePath());
    }

    private void assertResolutionFailure(File workspace, String message) throws Exception {
        Method resolveMethod = RunFromMiAgentBuilder.class.getDeclaredMethod("resolveRunnerExecutable", FilePath.class);
        resolveMethod.setAccessible(true);
        java.lang.reflect.InvocationTargetException failure = org.junit.Assert.assertThrows(
                java.lang.reflect.InvocationTargetException.class,
                () -> resolveMethod.invoke(new RunFromMiAgentBuilder(), new FilePath(workspace)));
        assertTrue(failure.getCause() instanceof IOException);
        assertTrue(failure.getCause().getMessage().contains(message));
    }

    @Test
    public void executeRunner_throwsWhenInstallerVariableMissing() throws Exception {
        RunFromMiAgentBuilder builder = new RunFromMiAgentBuilder();
        File sharedWorkspace = tempFolder.newFolder("shared-workspace-missing-exe");
        File runnerWorkspace = new File(sharedWorkspace, "runner-3");
        assertTrue(runnerWorkspace.mkdir());

        Method executeMethod = RunFromMiAgentBuilder.class.getDeclaredMethod(
                "executeRunner", JSONObject.class, Run.class, FilePath.class, Launcher.class, TaskListener.class, PrintStream.class);
        executeMethod.setAccessible(true);

        try {
            executeMethod.invoke(
                    builder,
                    new JSONObject(),
                    mock(FreeStyleBuild.class),
                    new FilePath(runnerWorkspace),
                    mock(Launcher.class),
                    mockListener(),
                    new PrintStream(System.out));
        } catch (java.lang.reflect.InvocationTargetException e) {
            assertTrue(e.getCause() instanceof IOException);
            assertTrue(e.getCause().getMessage().contains("UFT_AUTE_HOME is not set"));
            return;
        }
        throw new AssertionError("Expected IOException");
    }

    @Test
    public void readRunStatus_returnsReadableNativeStatusOrFailed() throws Exception {
        Method readStatus = RunFromMiAgentBuilder.class.getDeclaredMethod("readRunStatus", FilePath.class);
        readStatus.setAccessible(true);
        RunFromMiAgentBuilder builder = new RunFromMiAgentBuilder();

        assertEquals("Passed", readStatus.invoke(builder, runFolderWithResult("{\"native_status\":{\"id\":\"list_node.run_native_status.passed\"}}")));
        assertEquals("Not completed", readStatus.invoke(builder, runFolderWithResult("{\"native_status\":{\"logical_name\":\"list_node.run_native_status.not_completed\"}}")));
        assertEquals("Failed", readStatus.invoke(builder, runFolderWithResult("{\"native_status\":{\"name\":\"Failed\"}}")));
        assertEquals("Failed", readStatus.invoke(builder, runFolderWithResult("{\"id\":\"1\"}")));
    }

    @Test
    public void readRunStatus_reportsFailedWhenResultExceedsReadLimit() throws Exception {
        Method readStatus = RunFromMiAgentBuilder.class.getDeclaredMethod("readRunStatus", FilePath.class);
        readStatus.setAccessible(true);
        FilePath folder = runFolderWithResult("{\"native_status\":{\"id\":\"list_node.run_native_status.passed\"}}");

        System.setProperty(MIAgentConstants.Limits.MAX_RESULT_FILE_SIZE_PROPERTY, "16");
        try {
            assertEquals("Failed", readStatus.invoke(new RunFromMiAgentBuilder(), folder));
        } finally {
            System.clearProperty(MIAgentConstants.Limits.MAX_RESULT_FILE_SIZE_PROPERTY);
        }
    }

    @Test
    public void errorLineCapture_keepsFirstErrorLineAcrossChunkedWrites() throws Exception {
        RunFromMiAgentBuilder.ErrorLineCapture capture = new RunFromMiAgentBuilder.ErrorLineCapture();
        byte[] output = "starting\r\nError: ErrorCode: 42 - bad\r\nlater ErrorCode: 7\n".getBytes(StandardCharsets.UTF_8);
        for (int i = 0; i < output.length; i += 5) {
            capture.write(output, i, Math.min(5, output.length - i));
        }
        assertEquals("Error: ErrorCode: 42 - bad", capture.errorLine());

        RunFromMiAgentBuilder.ErrorLineCapture unterminated = new RunFromMiAgentBuilder.ErrorLineCapture();
        unterminated.write("ok\nErrorCode: 9 no newline".getBytes(StandardCharsets.UTF_8));
        assertEquals("ErrorCode: 9 no newline", unterminated.errorLine());

        RunFromMiAgentBuilder.ErrorLineCapture clean = new RunFromMiAgentBuilder.ErrorLineCapture();
        clean.write("all good\n".getBytes(StandardCharsets.UTF_8));
        assertNull(clean.errorLine());
    }

    private FilePath runFolderWithResult(String json) throws Exception {
        FilePath folder = new FilePath(tempFolder.newFolder());
        folder.child("run_steps_result.json").write(json, "UTF-8");
        return folder;
    }

    private Run<?, ?> mockBuild(String convertedTests, MIAgentBuildAction existingAction) throws Exception {
        Run<?, ?> build = mock(FreeStyleBuild.class);
        when(build.getNumber()).thenReturn(42);
        if (existingAction != null) {
            when(build.getAction(MIAgentBuildAction.class)).thenReturn(existingAction);
        }

        EnvVars env = new EnvVars();
        if (convertedTests != null) {
            env.put(TestsToRunConverter.DEFAULT_TESTS_TO_RUN_CONVERTED_PARAMETER, convertedTests);
        }
        when(build.getEnvironment(any(TaskListener.class))).thenReturn(env);
        return build;
    }

    private TaskListener mockListener() {
        TaskListener listener = mock(TaskListener.class);
        when(listener.getLogger()).thenReturn(new PrintStream(System.out));
        return listener;
    }
}