/**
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
using HpToolsLauncher.Properties;
using Mercury.TD.Client.Ota.QC9;
using System;
using System.Collections.Generic;
using System.Diagnostics;
using System.IO;
using System.Linq;
using System.Reflection;
using System.Runtime.InteropServices;
using System.Text;
using System.Text.RegularExpressions;
using System.Threading;
using System.Security;
using HpToolsLauncher.Utils.Alm;
using HpToolsLauncher.Utils;
using Microsoft.Win32;
using System.Xml;

namespace HpToolsLauncher
{
    public class AlmTestSetsRunner : RunnerBase, IDisposable
    {
        private static readonly char[] BACK_SLASH = new char[] { '\\' };
        private static readonly char[] COMMA = new char[] { ',' };
        private const char BackSlash = '\\';
        private const string BackSlash_ = "\\";

        private ITDConnection13 _tdConnection;
        private ITDConnection2 _tdConnectionOld;
        private const string TEST_DETAILS = "ID = {0}, TestSet = {1}, TestSetFolder = {2}";
        private const string XML_PARAMS_START_TAG = "<?xml version=\"1.0\"?><Parameters>";
        private const string XML_PARAM_NAME_VALUE = "<Parameter><Name><![CDATA[{0}]]></Name><Value><![CDATA[{1}]]></Value></Parameter>";
        private const string XML_PARAM_NAME_VALUE_TYPE = "<Parameter><Name><![CDATA[{0}]]></Name><Value><![CDATA[{1}]]></Value><Type><![CDATA[{2}]]></Type></Parameter>";
        private const string XML_PARAMS_END_TAG = "</Parameters>";
        private const string ALM_CLIENT_PATH = "ALM_CLIENT_PATH";
        private const string API_TEST = "SERVICE-TEST";
        private const string GUI_TEST = "QUICKTEST_TEST";
        private const string BUSINESS_PROCESS = "BUSINESS-PROCESS";
        private const string FLOW = "FLOW";
        private List<TestParameter> _params;
        private const string PASSWORD = "password";
        private const string REGSVR32_EXE = "regsvr32.exe";
        private static readonly string[] _filesToRegister = new string[] { "OTAClient.dll", "SharedLoginModule.dll", "WebClient.dll", "wexectrl.exe" };
        private static readonly string[] _CLSIDs = new string[] { "{C5CBD7B2-490C-45f5-8C40-B8C3D108E6D7}", "{DA0D834A-2BA1-4565-9E79-2BBC2B45AC9E}", "{52596835-C6ED-41A1-8713-E2F7CD2EBE8B}", "{F9A09099-1CF7-4965-8616-A5E69288BA8A}" };
        private const string _DLL = ".dll";
        private const string _EXE = ".exe";
        private const string SOFTWARE_WOW6432_CLASSES_CLSID_0 = @"Software\WOW6432Node\Classes\CLSID\{0}";
        private const string FILE_ISNT_REGISTERED = @"{0} is not registered in HKLM\{1}.";
        private const string ID = "ID";
        private const string NAME = "Name";
        private const string ORDERBY_MESSAGE = "Test sets will be executed in ascending order by {0}.";
        private const string EXECUTION_EVENT_NOTIFICATION = "Execution Event Notification";
        private readonly string _emailSummaryReceivers;
        private const string TC_DATA_OBJ = "TC_DATA_OBJ";
        private const string TC_ITERATIONS = "TC_ITERATIONS";
        private const string TC_STATUS = "TC_STATUS";
        private const string TC_EPARAMS = "TC_EPARAMS";
        private const string ST_DESCRIPTION = "ST_DESCRIPTION";
        private const string RN_DURATION = "RN_DURATION";
        private const string WAITING = "Waiting";
        private const string ERROR = "Error";
        private const string NO_RUN = "No Run";
        private const string RUNNING = "Running";
        private const string CONNECTING = "Connecting";
        private const string SUCCESS = "Success";
        private const string FINISHED = "Finished";
        private const string FINISHED_PASSED = "FinishedPassed";
        private const string FINISHED_FAILED = "FinishedFailed";
        private const string QC_WARNING_TEXT = "warning";
        private const string COLUMN = "COLUMN";
        private const string COLUMN_NAME = "column_name";
        private const string COLUMN_VALUE_TYPE = "column_value_type";
        private const string STRING = "String";
        private const string COL_FORMAT = "col{0}";
        private const string DEFAULT_COL_NAME_FORMAT = "{0}_{1}";
        private const char OPEN_BRACE = '{';
        private const char CLOSED_BRACE = '}';
        private const string COLS_XPATH = "//COLUMNS/COLUMN";
        private const string ROWS_XPATH = "//ROWADATA/ROW";
        private const string DP_MD_COLS_XPATH = "/DATAPACKET/METADATA/COLUMNS";
        private const string DP_SELECTION_XPATH = "/DATAPACKET/CONFIGURATION/SELECTION";
        private const string ITERATION_XML = "<DATAPACKET data_type=\"manual\"><CONFIGURATION><SELECTION first_sel_row=\"-1\" last_sel_row=\"-1\" /></CONFIGURATION><METADATA><COLUMNS /></METADATA><ROWADATA><ROW /></ROWADATA></DATAPACKET>";
        private const string INSTANCE_PARAMS_LOG_FORMAT = "Instance {0} ('{1}'); Jenkins parameter names: {2}";
        private const string BUILD_ITERATION_XML_MSG = "Build iteration from Test Plan parameter links.";
        private const string LINK_READ_WARN_FORMAT = "Warning: Could not read the parameter links of '{0}': {1}";
        private const string NO_LINKED_INPUT_ERR_FORMAT = "Test instance '{0}' has no saved Test Iterations and no linked input matched the supplied parameters. Verify the Test Plan input links or configure Test Iterations in Test Lab. Test set not started.";
        private const string NO_MATCHING_COL_ERR_FORMAT = "No supplied parameter matched a Test Iterations column of '{0}'. Test set not started.";
        private const string APPLY_ERR_FORMAT = "Failed to apply the parameters to the Test Iterations of '{0}': {1}. Test set not started.";
        private readonly Dictionary<ITSTest3, object> _bptOriginalDataObjs = new Dictionary<ITSTest3, object>();

        public ITDConnection13 TdConnection
        {
            get
            {
                if (_tdConnection == null)
                    CreateTdConnection();
                return _tdConnection;
            }
        }

        public ITDConnection2 TdConnectionOld
        {
            get
            {
                if (_tdConnectionOld == null)
                    CreateTdConnectionOld();
                return _tdConnectionOld;
            }
        }

        public bool Connected { get; set; }
        public string MQcServer { get; set; }
        public string MQcUser { get; set; }
        public string MQcProject { get; set; }
        public string MQcDomain { get; set; }
        public string FilterByName { get; set; }
        public bool IsFilterSelected { get; set; }
        public bool InitialTestRun { get; set; }
        public List<string> FilterByStatuses { get; set; }
        public List<string> TestSets { get; set; }
        public QcRunMode RunMode { get; set; }
        public string RunHost { get; set; }
        public TestStorageType Storage { get; set; }
        public double Timeout { get; set; }
        public bool SSOEnabled { get; set; }
        public string ClientID { get; set; }
        public string ApiKey { get; set; }
        public string TestSetsRunOrderByCriteria { get; set; }

        /// <summary>
        /// constructor
        /// </summary>
        /// <param name="qcServer"></param>
        /// <param name="qcUser"></param>
        /// <param name="qcPassword"></param>
        /// <param name="qcDomain"></param>
        /// <param name="qcProject"></param>
        /// <param name="intQcTimeout"></param>
        /// <param name="enmQcRunMode"></param>
        /// <param name="runHost"></param>
        /// <param name="qcTestSets"></param>
        /// <param name="isFilterSelected"></param>
        /// <param name="filterByName"></param>
        /// <param name="filterByStatuses"></param>
        /// <param name="initialTestRun"></param>
        /// <param name="testStorageType"></param>
        /// <param name="isSSOEnabled"></param>
        public AlmTestSetsRunner(
            string qcServer,
            string qcUser,
            string qcPassword,
            string qcDomain,
            string qcProject,
            double intQcTimeout,
            QcRunMode enmQcRunMode,
            string runHost,
            List<string> qcTestSets,
            List<TestParameter> @params,
            bool isFilterSelected,
            string filterByName,
            List<string> filterByStatuses,
            bool initialTestRun,
            TestStorageType testStorageType,
            bool isSSOEnabled,
            string qcClientId,
            string qcApiKey,
            string almTestSetsRunOrderByCriteria,
            string almEmailSummaryReceivers)
        {
            Timeout = intQcTimeout;
            RunMode = enmQcRunMode;
            RunHost = runHost;

            MQcServer = qcServer;
            MQcUser = qcUser;
            MQcProject = qcProject;
            MQcDomain = qcDomain;

            IsFilterSelected = isFilterSelected;
            FilterByName = filterByName;
            FilterByStatuses = filterByStatuses;
            InitialTestRun = initialTestRun;
            SSOEnabled = isSSOEnabled;
            ClientID = qcClientId;
            ApiKey = qcApiKey;
            TestSetsRunOrderByCriteria = almTestSetsRunOrderByCriteria;
            _emailSummaryReceivers = almEmailSummaryReceivers;

            RegisterAlmComponents(enmQcRunMode);

            Connected = ConnectToProject(MQcServer, MQcUser, qcPassword, MQcDomain, MQcProject, SSOEnabled, ClientID, ApiKey);
            TestSets = qcTestSets;
            _params = @params;
            Storage = testStorageType;
            if (!Connected)
            {
                Console.WriteLine("ALM Test set runner not connected");
                Environment.Exit((int)Launcher.ExitCodeEnum.Failed);
            }
        }

        private void RegisterAlmComponents(QcRunMode runMode)
        {
            if (runMode == QcRunMode.RUN_LOCAL)
            {
                try
                {
                    string workDir = GetAlmClientPath();
                    if (!workDir.IsNullOrEmpty())
                    {
                        ConsoleWriter.WriteLine("Registering ALM client components...");
                        foreach (string f in _filesToRegister)
                        {
                            DoRegisterDll(workDir, f);
                        }
                    }
                }
                catch (Exception ex)
                {
                    ConsoleWriter.WriteErrLine(string.Format("Failed to register ALM client components: {0}", ex.Message));
                }

                Console.WriteLine("Checking ALM client components...");
                for (int x = 0; x < _CLSIDs.Length; x++)
                {
                    CheckIfClsidIsRegistered(_CLSIDs[x], _filesToRegister[x]);
                }
            }
        }

        private static bool DoRegisterDll(string workDir, string fileName)
        {
            string fileFullPath = Path.Combine(workDir, fileName);
            if (!File.Exists(fileFullPath))
            {
                ConsoleWriter.WriteErrLine(string.Format("DLL file not found: {0}", fileFullPath));
                return false;
            }

            try
            {
                string extension = Path.GetExtension(fileName).ToLower();
                string dllOrExeFileName, args;
                if (extension == _DLL)
                {
                    dllOrExeFileName = REGSVR32_EXE;
                    args = string.Format(@"/s {0}", fileName);
                }
                else if (extension == _EXE)
                {
                    dllOrExeFileName = fileFullPath;
                    args = "/regserver";
                }
                else
                {
                    ConsoleWriter.WriteErrLine(string.Format("Unsupported file type: {0}", fileName));
                    return false;
                }

                ProcessStartInfo psi = new ProcessStartInfo();
                psi.FileName = dllOrExeFileName;
                psi.Arguments = args;
                psi.UseShellExecute = false;
                psi.CreateNoWindow = true;
                psi.RedirectStandardOutput = true;
                psi.RedirectStandardError = true;
                psi.WorkingDirectory = workDir;

                using (Process process = Process.Start(psi))
                {
                    process.WaitForExit();
                    return process.ExitCode == 0;
                }
            }
            catch (Exception ex)
            {
                ConsoleWriter.WriteErrLine(string.Format("Failed to register [{0}] : {1}", fileFullPath, ex.Message));
                return false;
            }
        }

        private string GetAlmClientPath()
        {
            string val = null;
            try
            {
                val = Environment.GetEnvironmentVariable(ALM_CLIENT_PATH, EnvironmentVariableTarget.User);
                if (val.IsNullOrEmpty())
                {
                    val = Environment.GetEnvironmentVariable(ALM_CLIENT_PATH, EnvironmentVariableTarget.Machine);
                }
            }
            catch (SecurityException)
            {
                ConsoleWriter.WriteErrLine("Insufficient permissions to read system environment variables.");
            }
            return val.IsNullOrWhiteSpace() ? null : val.Trim().TrimEnd(BackSlash);
        }

        private static void CheckIfClsidIsRegistered(string clsid, string filename)
        {
            try
            {
                string registryPath = string.Format(SOFTWARE_WOW6432_CLASSES_CLSID_0, clsid);
                using (RegistryKey key = Registry.LocalMachine.OpenSubKey(registryPath))
                {
                    bool isRegistered = key != null && key.SubKeyCount > 0;
                    if (!isRegistered)
                    {
                        Console.WriteLine(FILE_ISNT_REGISTERED, filename, registryPath);
                    }
                }
            }
            catch (UnauthorizedAccessException ex)
            {
                Console.WriteLine(string.Format("Access denied to registry: {0}", ex.Message));
            }
            catch (SecurityException ex)
            {
                Console.WriteLine(string.Format("Security exception: {0}", ex.Message));
            }
            catch (IOException ex)
            {
                Console.WriteLine(string.Format("IO exception occurred: {0}", ex.Message));
            }
            catch (Exception ex)
            {
                Console.WriteLine(string.Format("An unexpected error occurred: {0}", ex.Message));
            }
        }

        private class PathSorter
        {
            public static List<string> SortPaths(List<TestSetItem> items, string almTestSetsRunOrderByCriteria)
            {
                Node root = new Node(string.Empty);
                foreach (TestSetItem ts in items)
                {
                    // Path looks like: "\Folder1\Folder2\TestSetName"
                    var segments = ts.Path.Split(BACK_SLASH, StringSplitOptions.RemoveEmptyEntries);
                    root.AddPath(segments, 0, ts);
                }

                List<string> result = new List<string>();
                root.SortAndFlatten(result, string.Empty, almTestSetsRunOrderByCriteria);
                return result;
            }

            private class Node
            {
                private readonly string _name;
                private readonly Dictionary<string, Node> _children;
                private readonly List<TestSetItem> _leaves; // test sets directly under this node

                public string Name
                {
                    get { return _name; }
                }

                public Node(string name)
                {
                    _name = name;
                    _children = new Dictionary<string, Node>();
                    _leaves = new List<TestSetItem>();
                }

                public void AddPath(string[] segments, int index, TestSetItem item)
                {
                    // The last segment is the test set name
                    if (index >= segments.Length - 1)
                    {
                        _leaves.Add(item);
                        return;
                    }

                    string nextSegment = segments[index];
                    Node child;
                    if (!_children.TryGetValue(nextSegment, out child))
                    {
                        child = new Node(nextSegment);
                        _children[nextSegment] = child;
                    }
                    child.AddPath(segments, index + 1, item);
                }

                public void SortAndFlatten(List<string> result, string currentPath, string almTestSetsRunOrderByCriteria)
                {
                    // 1) Sort subfolders by folder name
                    foreach (var child in _children.Values.OrderBy(n => n.Name))
                    {
                        string childPath = currentPath.IsNullOrEmpty() ? child.Name : currentPath + BackSlash_ + child.Name;
                        child.SortAndFlatten(result, childPath, almTestSetsRunOrderByCriteria);
                    }

                    // 2) Sort test sets either by Name or by ID
                    IEnumerable<TestSetItem> sortedLeaves = almTestSetsRunOrderByCriteria == ID.ToLower() ?
                        _leaves.OrderBy(l => l.ID) :
                        _leaves.OrderBy(l => l.Name, StringComparer.OrdinalIgnoreCase);

                    foreach (var leaf in sortedLeaves)
                    {
                        result.Add(currentPath.IsNullOrEmpty() ? leaf.Name : currentPath + BackSlash_ + leaf.Name);
                    }
                }
            }
        }


        //------------------------------- Connection to QC --------------------------

        /// <summary>
        /// Creates a connection to QC (for ALM 12.60 and 15)
        /// </summary>
        private void CreateTdConnection()
        {
            Console.WriteLine("CreateTdConnection ...");
            Type type = Type.GetTypeFromProgID("TDApiOle80.TDConnection");

            if (type == null)
            {
                ConsoleWriter.WriteLine("Type.GetTypeFromProgID(\"TDApiOle80.TDConnection\") failed");
                Environment.Exit((int)Launcher.ExitCodeEnum.Failed);
            }

            try
            {
                object conn = Activator.CreateInstance(type);
                _tdConnection = conn as ITDConnection13;

            }
            catch (FileNotFoundException ex)
            {
                ConsoleWriter.WriteLine("Activator.CreateInstance(type) failed");
                ConsoleWriter.WriteLine(ex.Message);
                Environment.Exit((int)Launcher.ExitCodeEnum.Failed);
            }
        }

        /// <summary>
        /// Creates a connection to QC (for ALM 12.55)
        /// </summary>
        private void CreateTdConnectionOld()
        {
            Console.WriteLine("CreateTdConnectionOld ...");
            Type type = Type.GetTypeFromProgID("TDApiOle80.TDConnection");

            if (type == null)
            {
                ConsoleWriter.WriteLine("Type.GetTypeFromProgID(\"TDApiOle80.TDConnection\") failed");
                Environment.Exit((int)Launcher.ExitCodeEnum.Failed);
            }

            try
            {
                object conn = Activator.CreateInstance(type);
                _tdConnectionOld = conn as ITDConnection2;
            }
            catch (FileNotFoundException ex)
            {
                ConsoleWriter.WriteLine("Activator.CreateInstance(type) failed");
                ConsoleWriter.WriteLine(ex.Message);
                Environment.Exit((int)Launcher.ExitCodeEnum.Failed);
            }
        }

        /// <summary>
        /// Returns ALM QC installation URL
        /// </summary>
        /// <param name="qcServerUrl"></param>
        /// <returns></returns>
        private static string GetQcCommonInstallationUrl(string qcServerUrl)
        {
            return string.Format("{0}/TDConnectivity_index.html", qcServerUrl);
        }

        /// <summary>
        /// checks Qc version (used for link format, 10 and smaller is old) 
        /// </summary>
        /// <returns>true if this QC is an old one, false otherwise</returns>
        private bool CheckIsOldQc()
        {
            bool oldQc = false;
            if (TdConnection != null)
            {
                string ver, build;
                TdConnection.GetTDVersion(out ver, out build);
                if (ver != null)
                {
                    int intver;
                    int.TryParse(ver, out intver);
                    if (intver <= 10)
                        oldQc = true;
                }
                else
                {
                    oldQc = true;
                }
            }

            return oldQc;
        }

        /// <summary>
        /// connects to QC and logs in
        /// </summary>
        /// <param name="qcServerUrl"></param>
        /// <param name="qcLogin"></param>
        /// <param name="qcPass"></param>
        /// <param name="qcDomain"></param>
        /// <param name="qcProject"></param>
        /// <param name="ssoEnabled"></param>
        /// <returns></returns>
        private bool ConnectToProject(string qcServerUrl, string qcLogin, string qcPass, string qcDomain, string qcProject, bool ssoEnabled, string qcClientID, string qcApiKey)
        {
            if (qcServerUrl.IsNullOrWhiteSpace()
                || (qcLogin.IsNullOrWhiteSpace() && !ssoEnabled)
                || qcDomain.IsNullOrWhiteSpace()
                || qcProject.IsNullOrWhiteSpace()
                || (ssoEnabled && (qcClientID.IsNullOrWhiteSpace()
                || qcApiKey.IsNullOrWhiteSpace())))
            {
                ConsoleWriter.WriteLine(Resources.AlmRunnerConnParamEmpty);
                return false;
            }

            Console.WriteLine(string.Format("ConnectToProject: {0} {1} {2}", qcServerUrl, qcDomain, qcProject));
            if (TdConnection != null)
            {
                try
                {
                    if (!ssoEnabled)
                    {
                        Console.WriteLine("TdConnection.InitConnectionEx ...");
                        _tdConnection.InitConnectionEx(qcServerUrl);
                    }
                    else
                    {
                        Console.WriteLine("TdConnection.InitConnectionWithApiKey ...");
                        _tdConnection.InitConnectionWithApiKey(qcServerUrl, qcClientID, qcApiKey);
                    }
                }
                catch (Exception ex)
                {
                    ConsoleWriter.WriteLine(ex.Message);
                }
                if (_tdConnection.Connected)
                {
                    try
                    {
                        if (!ssoEnabled)
                        {
                            _tdConnection.Login(qcLogin, qcPass);
                        }
                    }
                    catch (Exception ex)
                    {
                        ConsoleWriter.WriteLine(ex.Message);
                    }

                    if (_tdConnection.LoggedIn)
                    {
                        try
                        {
                            _tdConnection.Connect(qcDomain, qcProject);
                        }
                        catch (Exception ex)
                        {
                            Console.WriteLine(ex.Message);
                        }

                        if (_tdConnection.ProjectConnected)
                        {
                            return true;
                        }

                        ConsoleWriter.WriteErrLine(Resources.AlmRunnerErrorConnectToProj);
                    }
                    else
                    {
                        ConsoleWriter.WriteErrLine(Resources.AlmRunnerErrorAuthorization);
                    }
                }
                else
                {
                    ConsoleWriter.WriteErrLine(string.Format(Resources.AlmRunnerServerUnreachable, qcServerUrl));
                }

                return false;
            }
            else //older versions of ALM (< 12.60) 
            {
                try
                {
                    TdConnectionOld.InitConnectionEx(qcServerUrl);
                }
                catch (Exception ex)
                {
                    ConsoleWriter.WriteLine(ex.Message);
                }

                if (_tdConnectionOld.Connected)
                {
                    try
                    {
                        _tdConnectionOld.Login(qcLogin, qcPass);
                    }
                    catch (Exception ex)
                    {
                        ConsoleWriter.WriteLine(ex.Message);
                    }

                    if (_tdConnectionOld.LoggedIn)
                    {
                        try
                        {
                            _tdConnectionOld.Connect(qcDomain, qcProject);
                        }
                        catch (Exception ex)
                        {
                            Console.WriteLine(ex.Message);
                        }

                        if (_tdConnectionOld.ProjectConnected)
                        {
                            return true;
                        }

                        ConsoleWriter.WriteErrLine(Resources.AlmRunnerErrorConnectToProj);
                    }
                    else
                    {
                        ConsoleWriter.WriteErrLine(Resources.AlmRunnerErrorAuthorization);
                    }
                }
                else
                {
                    ConsoleWriter.WriteErrLine(string.Format(Resources.AlmRunnerServerUnreachable, qcServerUrl));
                }

                return false;
            }
        }

        /// <summary>
        /// Returns error message for incorrect installation of Alm QC.
        /// </summary>
        /// <returns></returns>
        private string GetAlmNotInstalledError()
        {
            return "Could not create scheduler, please verify ALM client installation on run machine by downloading and in installing the add-in form: " + GetQcCommonInstallationUrl(MQcServer);
        }


        /// <summary>
        /// summarizes test steps after test has run
        /// </summary>
        /// <param name="test"></param>
        /// <returns>a string containing descriptions of step states and messages</returns>
        private string GetTestStepsDescFromQc(ITSTest test)
        {
            StringBuilder sb = new StringBuilder();
            try
            {
                //get runs for the test
                RunFactory runFactory = test.RunFactory;
                List runs = runFactory.NewList(string.Empty);
                if (runs.Count == 0)
                    return string.Empty;

                //get steps from run
                StepFactory stepFact = runs[runs.Count].StepFactory;
                List steps = stepFact.NewList(string.Empty);
                if (steps.Count == 0)
                    return string.Empty;

                //go over steps and format a string
                foreach (IStep step in steps)
                {
                    sb.Append("Step: " + step.Name);

                    if (!step.Status.IsNullOrWhiteSpace())
                        sb.Append(", Status: " + step.Status);

                    string desc = step[ST_DESCRIPTION] as string;

                    if (desc.IsNullOrEmpty()) continue;

                    desc = "\n\t" + desc.Trim().Replace("\n", "\t").Replace("\r", string.Empty);
                    if (!desc.IsNullOrWhiteSpace())
                        sb.AppendLine(desc);
                }
            }
            catch (Exception ex)
            {
                sb.AppendLine("Exception while reading step data: " + ex.Message);
            }
            return sb.ToString().TrimEnd();
        }


        //------------------------------- Retrieve test sets, test lists and filter tests --------------------------
        /// <summary>
        /// Get a QC folder
        /// </summary>
        /// <param name="testSet"></param>
        /// <returns>the folder object</returns>
        private ITestSetFolder GetFolder(string testSet)
        {
            ITestSetTreeManager tsTreeManager;
            if (TdConnection != null)
            {
                tsTreeManager = (ITestSetTreeManager)TdConnection.TestSetTreeManager;
            }
            else
            {
                tsTreeManager = (ITestSetTreeManager)TdConnectionOld.TestSetTreeManager;
            }


            ITestSetFolder tsFolder = null;
            try
            {
                tsFolder = (ITestSetFolder)tsTreeManager.get_NodeByPath(testSet);
            }
            catch (Exception ex)
            {
                // if we are here, then most likely the current testSet is not a folder, so it's not necessary to print the error in release mode
                Debug.WriteLine("Unable to retrieve test set folder: " + ex.Message);
            }

            return tsFolder;
        }

        /// <summary>
        /// Finds all folders in the TestSet list, scans their tree and adds all sets under the given folders.
        /// Updates the test sets by expanding the folders, and removing them, so only test sets remain in the collection.
        /// </summary>
        private void FindAllTestSetsUnderFolders()
        {
            List<string> extraSetsList = new List<string>();
            List<string> removeSetsList = new List<string>();

            //go over all the test sets / testSetFolders and check which is which
            foreach (string testSetOrFolder in TestSets)
            {
                //try getting the folder
                ITestSetFolder tsFolder = GetFolder("Root\\" + testSetOrFolder.TrimEnd(BACK_SLASH));

                //if it exists it's a folder and should be traversed to find all sets
                if (tsFolder != null)
                {
                    removeSetsList.Add(testSetOrFolder);
                    List<TestSetItem> setList = GetAllTestSetsFromDirTree(tsFolder);
                    List<string> orderedTests = new List<string>();
                    if (setList.Count > 1)
                    {
                        // Sort the setList: post-order traversal (deepest first), then alphabetically
                        orderedTests = PathSorter.SortPaths(setList, TestSetsRunOrderByCriteria);
                        extraSetsList.AddRange(orderedTests);
                    }
                }

            }

            TestSets.RemoveAll((a) => removeSetsList.Contains(a));
            TestSets.AddRange(extraSetsList);
        }

        private sealed class TestSetItem
        {
            public string Name { get; private set; }
            public string Path { get; private set; }
            public int ID { get; private set; }

            public TestSetItem(int id, string name, string path)
            {
                ID = id;
                Name = name;
                Path = path;
            }
        }

        /// <summary>
        /// Recursively find all test sets in the QC directory tree, starting from a given folder
        /// </summary>
        /// <param name="tsFolder"></param>
        /// <returns>the list of test sets</returns>
        private List<TestSetItem> GetAllTestSetsFromDirTree(ITestSetFolder tsFolder)
        {
            List<TestSetItem> retVal = new List<TestSetItem>();
            List children = tsFolder.FindChildren(string.Empty);
            List testSets = tsFolder.FindTestSets(string.Empty);

            if (testSets != null)
            {
                foreach (ITestSet childSet in testSets)
                {
                    string tsPath = childSet.TestSetFolder.Path;
                    tsPath = tsPath.Substring(5).Trim(BACK_SLASH);
                    string tsFullPath = string.Format(@"{0}\{1}", tsPath, childSet.Name);
                    TestSetItem testSet = new TestSetItem(childSet.ID, childSet.Name, tsFullPath.Trim());
                    retVal.Add(testSet);
                }
            }

            if (children != null)
            {
                foreach (ITestSetFolder childFolder in children)
                {
                    GetAllTestSetsFromDirTree(childFolder);
                }
            }
            return retVal;
        }

        /// <summary>
        /// Returns the test scheduled to run
        /// </summary>
        /// <param name="testSetList"></param>
        /// <param name="testSuiteName"></param>
        /// <param name="tsFolder"></param>
        /// <returns>the target test set</returns>
        public ITestSet GetTargetTestSet(List testSetList, string testSuiteName, ITestSetFolder tsFolder)
        {
            ITestSet targetTestSet = null;

            if (testSetList != null)
            {
                foreach (ITestSet testSet in testSetList)
                {
                    string tempName = testSet.Name;
                    var testSetFolder = testSet.TestSetFolder as ITestSetFolder;
                    try
                    {
                        if (tempName.Equals(testSuiteName, StringComparison.OrdinalIgnoreCase) && testSetFolder.NodeID == tsFolder.NodeID)
                        {
                            targetTestSet = testSet;
                            break;
                        }
                    }
                    catch (Exception ex)
                    {
                        ConsoleWriter.WriteLine(ex.Message);
                    }
                }
            }

            if (targetTestSet != null) { return targetTestSet; }

            return null;
        }


        /// <summary>
        /// Returns the list of tests in the set
        /// </summary>
        /// <param name="testStorageType"></param>
        /// <param name="tsFolder"></param>
        /// <param name="testSet"></param>
        /// <param name="tsName"></param>
        /// <param name="testSuiteName"></param>
        /// <param name="tsPath"></param>
        /// <param name="isTestPath"></param>
        /// <param name="testName"></param>
        /// <returns>list of tests in set</returns>
        public List GetTestListFromTestSet(TestStorageType testStorageType, ref ITestSetFolder tsFolder, string tsName, ref string testSuiteName, string tsPath, ref bool isTestPath, ref string testName)
        {
            if (testSuiteName == null) throw new ArgumentNullException("Missing test suite name");
            ITestSetTreeManager tsTreeManager;
            if (TdConnection != null)
            {
                _tdConnection.KeepConnection = true;
                tsTreeManager = (ITestSetTreeManager)_tdConnection.TestSetTreeManager;
            }
            else
            {
                _tdConnectionOld.KeepConnection = true;
                tsTreeManager = (ITestSetTreeManager)_tdConnectionOld.TestSetTreeManager;
            }

            try
            {
                tsFolder = (ITestSetFolder)tsTreeManager.get_NodeByPath(tsPath);
                isTestPath = false;
            }
            catch (COMException ex)
            {
                //not found
                tsFolder = null;
                ConsoleWriter.WriteLine(ex.Message + " Trying to find specific test(s) with the given name(s) on the defined path, optionally applying the set filters");
            }

            // test set not found, try to find specific test by path

            if (tsFolder == null)
            {
                // if test set path was not found, the path may points to specific test
                // remove the test name and try find test set with parent path
                try
                {
                    int pos = tsPath.LastIndexOf(BackSlash_, StringComparison.Ordinal) + 1;
                    testName = testSuiteName;
                    testSuiteName = tsPath.Substring(pos, tsPath.Length - pos);
                    tsPath = tsPath.Substring(0, pos - 1);
                    tsFolder = (ITestSetFolder)tsTreeManager.get_NodeByPath(tsPath);
                    isTestPath = true;
                }
                catch (COMException ex)
                {
                    tsFolder = null;
                    ConsoleWriter.WriteLine(ex.Message);
                }
            }

            if (tsFolder != null)
            {
                List testList = tsFolder.FindTestSets(testSuiteName);

                if (testList == null)
                {
                    // this means, there was no test sets with the specified name, we treat it as a single test, as if a user specified it
                    return null;
                }

                return testList;
            }

            //node wasn't found, folder = null

            return null;
        }

        /// <summary>
        /// Check if some test is contained or not in a tests list
        /// </summary>
        /// <param name="testList"></param>
        /// <param name="test"></param>
        /// <returns></returns>
        public bool ListContainsTest(List<ITSTest> testList, ITSTest test)
        {
            for (var index = testList.Count - 1; index >= 0; index--)
            {
                if (testList[index].TestName.Equals(test.TestName))
                {
                    return true;
                }
            }

            return false;
        }

        /// <summary>
        /// Filter a list of tests by different by name and/or status
        /// </summary>
        /// <param name="targetTestSet"></param>
        /// <param name="isTestPath"></param>
        /// <param name="testName"></param>
        /// <param name="isFilterSelected"></param>
        /// <param name="filterByStatuses"></param>
        /// <param name="filterByName"></param>
        /// <returns>the filtered list of tests</returns>
        public IList FilterTests(ITestSet targetTestSet, bool isTestPath, string testName, bool isFilterSelected, List<string> filterByStatuses, string filterByName, ref bool testExisted)
        {
            TSTestFactory tsTestFactory = targetTestSet.TSTestFactory;
            ITDFilter2 tdFilter = tsTestFactory.Filter;

            // DEF-673012 - causes problems when a non-existing and an existing specific test is given by the user, the list appears empty
            // tdFilter["TC_CYCLE_ID"] = targetTestSet.ID.ToString();
            // with commented out TC_CYCLE_ID, we get the initial testList by applying an empty filter
            IList testList = tsTestFactory.NewList(tdFilter.Text);

            List<ITSTest> testsFilteredByStatus = new List<ITSTest>();

            if (isFilterSelected.Equals(true) && (!filterByName.IsNullOrEmpty() || filterByStatuses.Count > 0))
            {
                //filter by status
                foreach (string status in filterByStatuses)
                {
                    tdFilter[TC_STATUS] = status;
                    IList statusList1 = tsTestFactory.NewList(tdFilter.Text);
                    for (int index = statusList1.Count; index > 0; index--)
                    {
                        testsFilteredByStatus.Add(statusList1[index]);
                    }
                }

                //filter by name
                for (int index = testList.Count; index > 0; index--)
                {
                    string tListIndexName = testList[index].Name;
                    string tListIndexTestName = testList[index].TestName;

                    if (!filterByName.IsNullOrEmpty())
                    {
                        if (filterByStatuses.Count == 0)
                        {
                            //only by name
                            if (!tListIndexName.ToLower().Contains(filterByName.ToLower()) &&
                            !tListIndexTestName.ToLower().Contains(filterByName.ToLower()))
                            {
                                testList.Remove(index);

                                if (isTestPath && testName.Equals(tListIndexTestName))
                                {
                                    testExisted = true;
                                }
                            }
                        }
                        else //by name and statuses
                        {
                            if (!tListIndexName.ToLower().Contains(filterByName.ToLower()) &&
                                !tListIndexTestName.ToLower().Contains(filterByName.ToLower()) &&
                                !ListContainsTest(testsFilteredByStatus, testList[index]))
                            {
                                testList.Remove(index);

                                if (isTestPath && testName.Equals(tListIndexTestName))
                                {
                                    testExisted = true;
                                }
                            }
                        }
                    }
                    else
                    {   //only by statuses
                        if (!ListContainsTest(testsFilteredByStatus, testList[index]))
                        {
                            testList.Remove(index);

                            if (isTestPath && testName.Equals(tListIndexTestName))
                            {
                                testExisted = true;
                            }
                        }
                    }
                }
            }

            if (isTestPath)
            {
                // index starts from 1 !!!
                int tListCount = 0;
                tListCount = testList.Count;

                // must loop from end to begin
                for (var index = tListCount; index > 0; index--)
                {
                    string tListIndexName = testList[index].Name;
                    string tListIndexTestName = testList[index].TestName;

                    if (!tListIndexName.IsNullOrEmpty() && !testName.IsNullOrEmpty() && !testName.Equals(tListIndexTestName))
                    {
                        testList.Remove(index);
                    }
                    else if (testName.Equals(tListIndexTestName))
                    {
                        testExisted = true;
                    }
                }
            }

            return testList;
        }

        /// <summary>
        /// Gets test index given it's name
        /// </summary>
        /// <param name="strName"></param>
        /// <param name="results"></param>
        /// <returns>the test index</returns>
        public int GetIndexOfTestIdentifiedByName(string strName, TestSuiteRunResults results)
        {
            return results.TestRuns.FindIndex(res => res.TestName == strName);
        }

        //------------------------------- Identify and set test parameters --------------------------
        /// <summary>
        /// Collect the inline parameters for the tests.
        /// </summary>
        /// <param name="tList"></param>
        /// <param name="strParams"></param>
        /// <param name="runDesc"></param>
        /// <param name="initialFullTsPath"></param>
        /// <param name="params"></param>
        private void CollectInlineTestParams(IList tList, string strParams, string initialFullTsPath, List<TestParameter> @params)
        {
            if (strParams.IsNullOrEmpty()) { return; }

            int idx = 1;

            foreach (ITSTest3 test in tList)
            {
                try
                {
                    if (test.Type.In(API_TEST, GUI_TEST, BUSINESS_PROCESS, FLOW))
                    {
                        CollectInlineParams(strParams, @params, idx);
                    }
                }
                catch (ArgumentException)
                {
                    ConsoleWriter.WriteErrLine(string.Format(Resources.AlmRunnerErrorParameterFormat, initialFullTsPath));
                }

                ++idx;
            }
        }

        /// <summary>
        /// Collect the parameters for the tests from the props (CI args).
        /// </summary>
        /// <param name="params"></param>
        /// <param name="testIdx"></param>
        private void CollectPropsTestParams(List<TestParameter> @params, int testIdx)
        {
            List<TestParameter> relevant = _params.FindAll(elem => elem.TestIdx == testIdx);
            @params.AddRange(relevant);
        }

        /// <summary>
        /// Schedule test instances to run.
        /// </summary>
        /// <param name="runDesc"></param>
        /// <param name="scheduler"></param>
        /// <param name="test"></param>
        /// <param name="idx"></param>
        private void ScheduleTest(TestSuiteRunResults runDesc, ITSScheduler scheduler, ITSTest3 test, int idx)
        {
            var runOnHost = RunHost;
            if (RunMode == QcRunMode.RUN_PLANNED_HOST)
            {
                runOnHost = test.HostName; //test["TC_HOST_NAME"]; //runHost;
            }

            //if host isn't taken from QC (PLANNED) and not from the test definition (REMOTE), take it from LOCAL (machineName)
            var hostName = runOnHost;
            if (RunMode == QcRunMode.RUN_LOCAL)
            {
                hostName = Environment.MachineName;
            }

            ConsoleWriter.WriteLine(string.Format(Resources.AlmRunnerDisplayTestRunOnHost, idx, test.Name, hostName));

            scheduler.RunOnHost[test.ID] = runOnHost;

            var testResults = new TestRunResults { TestName = test.Name };

            runDesc.TestRuns.Add(testResults);
        }

        /// <summary>
        /// Collects inline parameter values for an ALM test.
        /// </summary>
        /// <param name="strParams">The inline parameter specification.</param>
        /// <param name="testParams">The collection to populate.</param>
        /// <param name="idx">The test index.</param>
        private void CollectInlineParams(string strParams, IList<TestParameter> testParams, int idx)
        {
            if (strParams.IsNullOrWhiteSpace())
            {
                return;
            }

            string[] @params = strParams.Split(COMMA, StringSplitOptions.RemoveEmptyEntries);
            IList<string> paramNames, paramValues;

            if (!Helper.ValidateInlineParams(@params, out paramNames, out paramValues))
            {
                throw new ArgumentException();
            }

            for (int i = 0; i < @params.Length; ++i)
            {
                testParams.Add(new TestParameter(idx, paramNames[i], paramValues[i], null));
            }
        }

        /// <summary>
        /// gets the type for a QC test
        /// </summary>
        /// <param name="currentTest"></param>
        /// <returns></returns>
        private TestType GetTestType(dynamic currentTest)
        {
            string testType = currentTest.Test.Type;
            return testType.ToUpper() == API_TEST ? TestType.ST : TestType.QTP;
        }

        /// <summary>
        /// runs the tests given to the object.
        /// </summary>
        /// <returns></returns>
        public override TestSuiteRunResults Run()
        {
            if (!Connected)
                return null;

            TestSuiteRunResults activeRunDescription = new TestSuiteRunResults();

            //find all the testSets under given folders
            try
            {
                FindAllTestSetsUnderFolders();
            }
            catch (Exception ex)
            {
                ConsoleWriter.WriteErrLine(string.Format(Resources.AlmRunnerErrorBadQcInstallation, ex.Message, ex.StackTrace));
                return null;
            }

            ConsoleWriter.WriteLine(Resources.AlmRunnerStartingExecution);
            ConsoleWriter.WriteLine(string.Format(ORDERBY_MESSAGE, TestSetsRunOrderByCriteria == ID.ToLower() ? ID : NAME));
            // we start the timer, it is important for the timeout
            Stopwatch swForTimeout = Stopwatch.StartNew();

            int idx = 1;
            List<TestSetResult> testSetResults = new List<TestSetResult>();
            //run all the TestSets
            foreach (string testSetItem in TestSets)
            {
                string testSet = testSetItem.TrimEnd(BACK_SLASH);
                string tsName = testSet;
                string testSetDir = string.Empty;
                string inlineTestParams = string.Empty;

                int paramStart = testSet.IndexOf(" \"", StringComparison.Ordinal);
                if (paramStart != -1)
                {
                    // Inline parameters start with a quoted name. This also supports
                    // the optional quotes around the complete test-set path.
                    inlineTestParams = testSet.Substring(paramStart + 1).Trim(BACK_SLASH);
                    testSet = testSet.Substring(0, paramStart).Trim(BACK_SLASH).Trim('"');
                }

                int pos = testSet.LastIndexOf('\\');
                if (pos != -1)
                {
                    testSetDir = testSet.Substring(0, pos).Trim(BACK_SLASH).Trim('"');
                    tsName = testSet.Substring(pos + 1).Trim(BACK_SLASH).Trim('"');
                }
                else
                {
                    tsName = testSet.Trim('"');
                }

                TestSuiteRunResults runResults = RunTestSet(testSetDir, tsName, inlineTestParams, swForTimeout, idx, testSetItem);
                if (runResults != null)
                {
                    activeRunDescription.AppendResults(runResults);
                    if (_emailSummaryReceivers != null && _emailSummaryReceivers.Length > 0)
                    {
                        TestSetResult testSetRes = new TestSetResult
                        {
                            TestSetName = tsName,
                            TestSetPath = testSetItem,
                            FinishedAt = DateTime.Now,
                            Tests = runResults.TestRuns.Select(test => new TestRunResult
                            {
                                TestName = test.TestName,
                                Status = test.TestState.ToString(),
                                Message = !test.ErrorDesc.IsNullOrWhiteSpace() ? test.ErrorDesc : test.FailureDesc,
                                AlmLink = GetTestRunLink(test.PrevRunId)
                            }).ToList(),
                            CumulativeSummary = string.Format(
                                "Tests: {0}, Failures: {1}, Errors: {2}, Warnings: {3}, Total Run Time: {4}",
                                runResults.NumTests,
                                runResults.NumFailures,
                                runResults.NumErrors,
                                runResults.NumWarnings,
                                runResults.TotalRunTime
                            )
                        };
                        testSetResults.Add(testSetRes);
                    }
                }

                // if the run has cancelled, because of timeout, we should terminate the build
                if (_isRunCancelled)
                    break;
                ++idx;
            }

            if (testSetResults.Count > 0 && !_emailSummaryReceivers.IsNullOrWhiteSpace())
            {
                ReportContext reportContext = new ReportContext
                {
                    ServerUrl = MQcServer,
                    Domain = MQcDomain,
                    Project = MQcProject,
                    User = MQcUser,
                    TestSets = testSetResults
                };

                AlmHtmlReportBuilder htmlBuilder = new AlmHtmlReportBuilder();
                string htmlReportPage = htmlBuilder.BuildReport(reportContext);
                _tdConnection.SendMail(SendTo: _emailSummaryReceivers, Subject: EXECUTION_EVENT_NOTIFICATION, Message: htmlReportPage);
            }
            return activeRunDescription;
        }

        /// <summary>
        /// Runs a test set with given parameters (and a valid connection to the QC server)
        /// </summary>
        /// <param name="tsFolderName">testSet folder name</param>
        /// <param name="tsName">testSet name</param>
        /// <param name="inlineTestParams"></param>
        /// <param name="swForTimeout"></param>
        /// <param name="testIdx"></param>
        /// <returns></returns>
        public TestSuiteRunResults RunTestSet(string tsFolderName, string tsName, string inlineTestParams, Stopwatch swForTimeout, int testIdx, string testSetItem)
        {
            string testSuiteName = tsName.Trim();
            ITestSetFolder tsFolder = null;
            string tsPath = string.Format(@"Root\{0}", tsFolderName);
            string initialFullTsPath = string.Format(@"{0}\{1}", tsPath, tsName);
            bool isTestPath = false;
            string currentTestSetInstances = string.Empty, testName = string.Empty;
            TestSuiteRunResults runDesc = new TestSuiteRunResults();
            TestRunResults activeTestDesc = new TestRunResults();
            List testSetList = null;

            ConsoleWriter.WriteLine(Resources.GeneralDoubleSeperator);

            //get list of test sets
            try
            {
                testSetList = GetTestListFromTestSet(Storage, ref tsFolder, tsName, ref testSuiteName, tsPath, ref isTestPath, ref testName);
            }
            catch (Exception ex)
            {
                ConsoleWriter.WriteErrLine("Unable to retrieve the list of tests");
                ConsoleWriter.WriteErrLine(string.Format(Resources.AlmRunnerCantFindTest, initialFullTsPath));
                ConsoleWriter.WriteLine(ex.Message);
            }

            if (testSetList == null)
            {
                ConsoleWriter.WriteErrLine(string.Format(Resources.AlmRunnerCantFindTest, initialFullTsPath));
                UpdateTestResultsIfTestErrorAppearedBeforeRun(ref runDesc, ref activeTestDesc, initialFullTsPath, string.Format(Resources.AlmRunnerCantFindTest, activeTestDesc.TestPath));

                return runDesc;
            }

            //get target test set
            ITestSet targetTestSet = null;
            try
            {
                targetTestSet = GetTargetTestSet(testSetList, testSuiteName, tsFolder);
            }
            catch (Exception)
            {
                ConsoleWriter.WriteErrLine("Empty target test set list");
            }

            if (targetTestSet == null)
            {
                ConsoleWriter.WriteErrLine(string.Format(Resources.AlmRunnerCantFindTest, initialFullTsPath));
                UpdateTestResultsIfTestErrorAppearedBeforeRun(ref runDesc, ref activeTestDesc, initialFullTsPath, string.Format(Resources.AlmRunnerCantFindTest, activeTestDesc.TestPath));

                return runDesc;
            }

            ConsoleWriter.WriteLine(string.Format("TestSet {0}: ID = {1}, Name = {2}, Path = \"{3}\"", testIdx, targetTestSet.ID, targetTestSet.Name, tsFolderName));
            ConsoleWriter.WriteLine(Resources.SingleSeperator);

            //start execution
            ITSScheduler scheduler = null;
            try
            {
                //need to run this to install everything needed http://AlmServer:8080/qcbin/start_a.jsp?common=true
                //start the scheduler
                scheduler = targetTestSet.StartExecution(string.Empty);
                currentTestSetInstances = GetTestInstancesString(targetTestSet);
            }
            catch (Exception ex)
            {
                Console.WriteLine(ex.Message);
            }

            if (scheduler == null)
            {
                ConsoleWriter.WriteErrLine(GetAlmNotInstalledError());

                //proceeding with program execution is tasteless, since nothing will run without a properly installed QC.
                Environment.Exit((int)Launcher.ExitCodeEnum.Failed);
            }

            //filter tests
            bool testExisted = false;
            var filteredTestList = FilterTests(targetTestSet, isTestPath, testName, IsFilterSelected, FilterByStatuses, FilterByName, ref testExisted);

            //set run host
            try
            {
                //set up for the run depending on where the test instances are to execute
                switch (RunMode)
                {
                    case QcRunMode.RUN_LOCAL:
                        // run all tests on the local machine
                        scheduler.RunAllLocally = true;
                        break;
                    case QcRunMode.RUN_REMOTE:
                        // run tests on a specified remote machine
                        scheduler.TdHostName = RunHost;
                        break;
                    // RunAllLocally must not be set for remote invocation of tests. As such, do not do this: Scheduler.RunAllLocally = False
                    case QcRunMode.RUN_PLANNED_HOST:
                        // run on the hosts as planned in the test set
                        scheduler.RunAllLocally = false;
                        break;
                }
            }
            catch (Exception ex)
            {
                ConsoleWriter.WriteErrLine(string.Format(Resources.AlmRunnerProblemWithHost, ex.Message));
            }

            //set test parameters
            if (filteredTestList.Count > 0)
            {
                // placeholder list for test parameters
                List<TestParameter> @params = new List<TestParameter>();

                CollectInlineTestParams(filteredTestList, inlineTestParams, initialFullTsPath, @params);
                CollectPropsTestParams(@params, testIdx);

                try
                {
                    CheckForDuplicateParams4Test(@params);
                }
                catch (ArgumentException)
                {
                    ConsoleWriter.WriteErrLine(Resources.AlmDuplicateParameter);
                    throw;
                }

                // we prepare individual lists for the tests
                // while we check for duplicates
                // and then we set the test parameters

                int index = 1;
                foreach (ITSTest3 test in filteredTestList)
                {
                    string paramErr = SetParams(test, @params);
                    if (paramErr != null)
                    {
                        ConsoleWriter.WriteErrLine(paramErr);
                        RestoreBPTTestParams();
                        UpdateTestResultsIfTestErrorAppearedBeforeRun(ref runDesc, ref activeTestDesc, initialFullTsPath, paramErr);
                        return runDesc;
                    }

                    ScheduleTest(runDesc, scheduler, test, index);
                    ++index;
                }
            }

            // isTestPath is only true, if a specific test was given by the user
            // if, the filteredTestList is empty, because of the filtering, we should not set the job status to failed
            // only if the specific given test was not found
            if (filteredTestList.Count == 0 && isTestPath && !testExisted)
            {
                //this will make sure run will fail at the end. (since there was an error)
                ConsoleWriter.WriteErrLine(string.Format(Resources.AlmRunnerCantFindTest, initialFullTsPath));

                UpdateTestResultsIfTestErrorAppearedBeforeRun(ref runDesc, ref activeTestDesc, initialFullTsPath, string.Format(Resources.AlmRunnerCantFindTest, activeTestDesc.TestPath));
                return runDesc;
            }
            else if (filteredTestList.Count == 0)
            {
                ConsoleWriter.WriteLine(Resources.AlmTestSetsRunnerNoTestAfterApplyingFilters);
                return null;
            }

            //start test runner
            Stopwatch sw = Stopwatch.StartNew();

            try
            {
                //tests are actually run
                scheduler.Run(filteredTestList);
            }
            catch (Exception ex)
            {
                ConsoleWriter.WriteErrLine(Resources.AlmRunnerRunError + ex.Message);
                RestoreBPTTestParams();
                return null;
            }

            ConsoleWriter.WriteLine(Resources.AlmRunnerSchedStarted + DateTime.Now.ToString(Launcher.DateFormat));
            ConsoleWriter.WriteLine(Resources.SingleSeperator);

            IExecutionStatus executionStatus = scheduler.ExecutionStatus;

            ITSTest prevTest = null;
            ITSTest currentTest = null;
            string abortFilename = string.Format(@"{0}\stop{1}.txt", Path.GetDirectoryName(Assembly.GetExecutingAssembly().Location), Launcher.UniqueTimeStamp);

            //update run result description
            UpdateTestsResultsDescription(ref activeTestDesc, runDesc, scheduler, targetTestSet, currentTestSetInstances, Timeout, executionStatus, swForTimeout, ref prevTest, ref currentTest, abortFilename, testSetItem);

            //done with all tests, stop collecting output in the testRun object.
            ConsoleWriter.ActiveTestRun = null;

            // the run is finished, keep the applied values on the instances so they match the latest run report
            _bptOriginalDataObjs.Clear();

            string testPath;
            if (isTestPath)
            {
                testPath = string.Format(@"Root\{0}\", tsFolderName);
            }
            else
            {
                testPath = string.Format(@"Root\{0}\{1}\", tsFolderName, testSuiteName);
            }

            // if the run has been cancelled and a timeout is set, which has elapsed, skip this part, we are going to do it later with some corrections
            if (!_isRunCancelled && (Timeout == -1 || swForTimeout.Elapsed.TotalSeconds < Timeout))
                SetTestResults(ref currentTest, executionStatus, targetTestSet, activeTestDesc, runDesc, testPath, abortFilename);

            // update the total runtime
            runDesc.TotalRunTime = sw.Elapsed;

            // test has executed in time
            if (Timeout == -1 || swForTimeout.Elapsed.TotalSeconds < Timeout)
            {
                ConsoleWriter.WriteLine(string.Format(Resources.AlmRunnerTestsetDone, testSuiteName, DateTime.Now.ToString(Launcher.DateFormat)));
            }
            else
            {
                ConsoleWriter.WriteLine(Resources.SmallDoubleSeparator);
                ConsoleWriter.WriteLine(Resources.GeneralTimedOut);
                ConsoleWriter.WriteLine(">>> Updating currently scheduled tests' state");
                ConsoleWriter.WriteLine(">>> Setting all non-finished scheduled tests' state to 'Error'");
                ConsoleWriter.WriteLine(Resources.SmallDoubleSeparator);

                // we refresh the current test set instances' status
                executionStatus.RefreshExecStatusInfo(currentTestSetInstances, true);

                // stop all currently scheduled tests
                scheduler.Stop(currentTestSetInstances);

                // we should re-check every current test instances' status to perfectly match ALM statuses
                UpdateTestResultsAfterAbort(executionStatus, targetTestSet, runDesc, testPath);

                // scheduler process may not be terminated - this process is not terminated by the aborter
                TerminateSchedulerIfNecessary();

                Launcher.ExitCode = Launcher.ExitCodeEnum.Aborted;

                ConsoleWriter.WriteLine(string.Format(Resources.AlmRunnerTestsetAborted, testSuiteName, DateTime.Now.ToString(Launcher.DateFormat)));
            }

            return runDesc;
        }

        /// <summary>
        /// Sets the Test's parameters.
        /// </summary>
        /// <param name="test"></param>
        /// <param name="params"></param>
        private string SetParams(ITSTest3 test, List<TestParameter> @params)
        {
            ConsoleWriter.WriteLine("SetParams: test.Type = " + test.Type);
            switch (test.Type)
            {
                case API_TEST:
                    SetAPITestParams(test, @params);
                    break;
                case GUI_TEST:
                    SetGUITestParams(test, @params);
                    break;
                case BUSINESS_PROCESS:
                case FLOW:
                    return SetTestIterationParams(test, @params);
            }
            return null;
        }

        /// <summary>
        /// Applies the parameters to the Test Iterations (TC_DATA_OBJ) of a Business Process test instance, for the current run only.
        /// The values are kept after the run; the original Test Iterations are restored by RestoreBPTTestParams only if the run does not start.
        /// </summary>
        /// <param name="test">The Business Process test instance.</param>
        /// <param name="params">The parameter values to apply.</param>
        /// <returns>null on success, otherwise the error message.</returns>
        private string SetTestIterationParams(ITSTest3 test, List<TestParameter> @params)
        {
            if (@params.Count == 0) return null;

            try
            {
                test.Refresh();
                object originalDataObj = test[TC_DATA_OBJ];
                string iterationsXml = Convert.ToString(originalDataObj);
                ConsoleWriter.WriteLine(string.Format(INSTANCE_PARAMS_LOG_FORMAT, test.ID, test.TestName, string.Join(", ", @params.Select(p => p.ParamName))));
                List<BPTInputLink> links;
                string error;
                XmlDocument doc = LoadBPTIterationDoc(test, @params, iterationsXml, out links, out error);
                if (doc == null) return error;

                if (!ApplyBPTParams(test, @params, doc, links))
                    return string.Format(NO_MATCHING_COL_ERR_FORMAT, test.TestName);

                if (!_bptOriginalDataObjs.ContainsKey(test))
                    _bptOriginalDataObjs[test] = originalDataObj;

                XmlNodeList rows = EnsureIterationSelectionAndGetRows(doc);
                if (rows != null && rows.Count > 0)
                    test[TC_ITERATIONS] = string.Format("1;0;{0}", rows.Count - 1);
                test[TC_DATA_OBJ] = doc.OuterXml;
                test.Post();
                test.Refresh();
                return null;
            }
            catch (Exception ex)
            {
                if (ex is XmlException || ex is COMException)
                    return string.Format(APPLY_ERR_FORMAT, test.TestName, ex.Message);
                throw;
            }
        }

        private static XmlNodeList EnsureIterationSelectionAndGetRows(XmlDocument doc)
        {
            XmlElement selection = doc.SelectSingleNode(DP_SELECTION_XPATH) as XmlElement;
            XmlNodeList rows = doc.SelectNodes(ROWS_XPATH);
            if (selection == null || rows == null || rows.Count == 0) return null;

            selection.SetAttribute("first_sel_row", "0");
            selection.SetAttribute("last_sel_row", (rows.Count - 1).ToString());
            return rows;
        }

        private static XmlDocument LoadBPTIterationDoc(ITSTest3 test, List<TestParameter> @params, string iterationsXml, out List<BPTInputLink> links, out string error)
        {
            links = null;
            error = null;
            XmlDocument doc = new XmlDocument();
            if (!iterationsXml.IsNullOrWhiteSpace())
            {
                doc.LoadXml(iterationsXml);
                return doc;
            }

            ConsoleWriter.WriteLine(BUILD_ITERATION_XML_MSG);
            links = GetBPTParamLinks(test);
            doc.LoadXml(ITERATION_XML);
            if (!AddBPTIterationCols(doc, @params, links))
                error = string.Format(NO_LINKED_INPUT_ERR_FORMAT, test.TestName);
            return error == null ? doc : null;
        }

        private static bool AddBPTIterationCols(XmlDocument doc, List<TestParameter> @params, List<BPTInputLink> links)
        {
            XmlNode cols = doc.SelectSingleNode(DP_MD_COLS_XPATH);
            if (cols == null) return false;

            IEnumerable<string> colNames;
            if (links.IsNullOrEmpty())
            {
                colNames = @params.Select(p => p.ParamName);
            }
            else
            {
                colNames = links.Where(link => HasAnyBPTParam(@params, link)).Select(link => link.TestParamName);
            }

            foreach (string colName in colNames.Where(name => !name.IsNullOrWhiteSpace()).Distinct(StringComparer.OrdinalIgnoreCase))
            {
                AddBPTIterationCol(doc, cols, colName);
            }

            return cols.HasChildNodes;
        }

        private static void AddBPTIterationCol(XmlDocument doc, XmlNode cols, string columnName)
        {
            XmlElement col = doc.CreateElement(COLUMN);
            col.SetAttribute(COLUMN_NAME, columnName);
            col.SetAttribute(COLUMN_VALUE_TYPE, STRING);
            cols.AppendChild(col);
        }

        private static bool ApplyBPTParams(ITSTest3 test, List<TestParameter> @params, XmlDocument doc, List<BPTInputLink> links)
        {
            XmlNodeList cols = doc.SelectNodes(COLS_XPATH);
            XmlNodeList rows = doc.SelectNodes(ROWS_XPATH);
            if (rows.Count == 0) return false;

            bool applied = false;
            for (int i = 0; i < cols.Count; i++)
            {
                TestParameter testParam = FindBPTParam(test, @params, (XmlElement)cols[i], i, cols.Count, ref links);
                if (testParam == null) continue;

                foreach (XmlElement row in rows)
                    row.SetAttribute(string.Format(COL_FORMAT, i + 1), testParam.ParamVal);
                applied = true;

                if (testParam.ParamType == PASSWORD)
                    ConsoleWriter.WriteLine(string.Format(Resources.GeneralParameterUsageMask, testParam.ParamName));
                else
                    ConsoleWriter.WriteLine(string.Format(Resources.GeneralParameterUsage, testParam.ParamName, testParam.ParamVal));
            }
            return applied;
        }

        private static TestParameter FindBPTParam(ITSTest3 test, List<TestParameter> @params, XmlElement column, int columnIndex, int columnCount, ref List<BPTInputLink> links)
        {
            string colName = column.GetAttribute(COLUMN_NAME);
            TestParameter testParam = @params.LastOrDefault(p => colName.MatchesSuppliedParamName(p.ParamName));
            if (testParam != null) return testParam;

            if (links == null)
                links = GetBPTParamLinks(test);
            BPTInputLink link = links.FirstOrDefault(l => colName.EquivalentTo(l.TestParamName))
                             ?? links.FirstOrDefault(l => colName.EquivalentTo(l.DefaultName))
                             ?? (links.Count == columnCount ? links[columnIndex] : null);
            if (link == null) return null;

            testParam = @params.LastOrDefault(p => link.TestParamName.MatchesSuppliedParamName(p.ParamName) || link.ComponentParamName.MatchesSuppliedParamName(p.ParamName) || link.DefaultName.MatchesSuppliedParamName(p.ParamName));
            // a stale column name is ignored at runtime (defaults are used), so use the current Test Plan name for this run
            if (testParam != null && !colName.EquivalentTo(link.TestParamName))
                column.SetAttribute(COLUMN_NAME, link.TestParamName);
            return testParam;
        }

        private static bool HasAnyBPTParam(List<TestParameter> @params, BPTInputLink link)
        {
            foreach (TestParameter param in @params)
            {
                if (link.TestParamName.MatchesSuppliedParamName(param.ParamName) || link.ComponentParamName.MatchesSuppliedParamName(param.ParamName) || link.DefaultName.MatchesSuppliedParamName(param.ParamName))
                    return true;
            }
            return false;
        }

        private class BPTInputLink
        {
            private readonly string _componentParamName;
            private readonly string _testParamName;
            private readonly string _defaultName;

            public BPTInputLink(string componentParamName, string componentName, string testParamName)
            {
                _componentParamName = componentParamName;
                _testParamName = testParamName;
                _defaultName = string.Format(DEFAULT_COL_NAME_FORMAT, componentParamName, componentName);
            }

            public string ComponentParamName { get { return _componentParamName; } }
            public string TestParamName { get { return _testParamName; } }
            public string DefaultName { get { return _defaultName; } }
        }

        /// <summary>
        /// Read-only: returns the component inputs linked to BPT test parameters (first iteration, in order).
        /// A linked input holds the test parameter reference as its value, e.g. "{FName-TwoParams}".
        /// </summary>
        private static List<BPTInputLink> GetBPTParamLinks(ITSTest3 test)
        {
            List<BPTInputLink> links = new List<BPTInputLink>();
            try
            {
                IBusinessProcess bp = test.Test as IBusinessProcess;
                if (bp == null) return links;
                bp.Load();
                foreach (IBPComponent2 component in bp.BPComponents)
                {
                    foreach (IBPIteration2 iteration in component.Iterations)
                    {
                        foreach (IBPIterationParam iterationParam in iteration.IterationParams)
                        {
                            IBPParam bpParam = iterationParam.BPParameter as IBPParam;
                            string value = iterationParam.Value;
                            if (bpParam == null || bpParam.ComponentParamIsOut != 0 || value == null) continue;
                            value = value.Trim();
                            if (value.Length <= 2 || value[0] != OPEN_BRACE || value[value.Length - 1] != CLOSED_BRACE) continue;
                            string testParamName = value.Substring(1, value.Length - 2);
                            if (links.Any(l => l.TestParamName == testParamName)) continue;
                            links.Add(new BPTInputLink(bpParam.ComponentParamName, component.Name, testParamName));
                        }
                    }
                }
            }
            catch (COMException ex)
            {
                ConsoleWriter.WriteLine(string.Format(LINK_READ_WARN_FORMAT, test.TestName, ex.Message));
            }
            return links;
        }

        /// <summary>
        /// Restores the original Test Iterations of the BPT instances when the run could not be started.
        /// </summary>
        private void RestoreBPTTestParams()
        {
            foreach (KeyValuePair<ITSTest3, object> pair in _bptOriginalDataObjs)
            {
                try
                {
                    pair.Key.Refresh();
                    pair.Key[TC_DATA_OBJ] = pair.Value;
                    pair.Key.Post();
                }
                catch (COMException ex)
                {
                    ConsoleWriter.WriteErrLine(string.Format("Failed to restore the Test Iterations of '{0}' (HRESULT 0x{1:X8}): {2}. Original value: {3}", pair.Key.TestName, ex.ErrorCode, ex.Message, pair.Value));
                }
            }
            _bptOriginalDataObjs.Clear();
        }

        /// <summary>
        /// Sets the GUI Test's parameters.
        /// </summary>
        /// <param name="test"></param>
        /// <param name="params"></param>
        private static void SetGUITestParams(ITSTest3 test, List<TestParameter> @params)
        {
            Console.WriteLine("SetGUITestParams ...");
            var xmlParams = new StringBuilder();

            if (@params.Count > 0)
            {
                xmlParams.Append(XML_PARAMS_START_TAG);
                foreach (var param in @params)
                {
                    xmlParams.AppendFormat(XML_PARAM_NAME_VALUE_TYPE, SecurityElement.Escape(param.ParamName), SecurityElement.Escape(param.ParamVal), param.ParamType);
                }
                xmlParams.Append(XML_PARAMS_END_TAG);
            }

            if (xmlParams.Length <= 0) return;

            @params.ForEach(elem =>
            {
                if (elem.ParamType == PASSWORD)
                    ConsoleWriter.WriteLine(string.Format(Resources.GeneralParameterUsageMask, elem.ParamName));
                else
                    ConsoleWriter.WriteLine(string.Format(Resources.GeneralParameterUsage, elem.ParamName, elem.ParamVal));
            }
            );

            test[TC_EPARAMS] = xmlParams.ToString();
            test.Post();
        }

        /// <summary>
        /// Sets the API Test's parameters.
        /// </summary>
        /// <param name="test"></param>
        /// <param name="params"></param>
        private static void SetAPITestParams(ITSTest3 test, List<TestParameter> @params)
        {
            Console.WriteLine("SetAPITestParams ...");
            ISupportParameterValues paramTestValues = (ISupportParameterValues)test;
            ParameterValueFactory paramValFactory = paramTestValues.ParameterValueFactory;
            List listOfParams = paramValFactory.NewList(string.Empty);

            foreach (ParameterValue param in listOfParams)
            {
                // we search for the paramter by name in the relevant list, if found we set it, otherwise skip this parameter from the factory
                string name = param.Name;
                TestParameter tmpParam = @params.Find(elem => elem.ParamName.Equals(name));

                if (tmpParam == null) continue;

                param.ActualValue = tmpParam.ParamVal;
                param.Post();

                ConsoleWriter.WriteLine(string.Format(Resources.GeneralParameterUsage, tmpParam.ParamName, tmpParam.ParamVal));
            }
        }

        /// <summary>
        /// Checks if the parameter list contains duplicates, throws ArgumentException because uses a Dictionary internally.
        /// </summary>
        /// <param name="params"></param>
        private static void CheckForDuplicateParams4Test(List<TestParameter> @params)
        {
            // throws argumentexception if duplicate found
            Dictionary<string, object> tmpParams = new Dictionary<string, object>();
            @params.ForEach(param => tmpParams.Add(param.ParamName, param.ParamVal));
        }

        /// <summary>
        /// Terminates wexectrl process which belongs to the current HpToolsLauncher process
        /// </summary>
        private void TerminateSchedulerIfNecessary()
        {
            Process exeCtrl = Process.GetProcessesByName("wexectrl").Where(p => p.SessionId == Process.GetCurrentProcess().SessionId).FirstOrDefault();

            if (exeCtrl != null)
            {
                exeCtrl.Kill();
            }
        }

        /// <summary>
		/// Iterates over the currently scheduled tests and updates their status according to their run status, if the test is already in a finished state, it won't update it,
        /// if it is in a non-finished state it sets to 'Error'
		/// </summary>
		/// <param name="executionStatus"></param>
		/// <param name="targetTestSet"></param>
		/// <param name="runDesc"></param>
		private void UpdateTestResultsAfterAbort(IExecutionStatus executionStatus, ITestSet targetTestSet, TestSuiteRunResults runDesc, string testPath)
        {
            ITSTest currentTest;
            TestRunResults testDesc;
            TestState prevState;

            for (var k = 1; k <= executionStatus.Count; ++k)
            {
                TestExecStatus testExecStatusObj = executionStatus[k];
                currentTest = targetTestSet.TSTestFactory[testExecStatusObj.TSTestId];

                if (currentTest == null)
                {
                    continue;
                }

                testDesc = UpdateTestStatus(runDesc, targetTestSet, testExecStatusObj, true);

                prevState = testDesc.TestState;

                // if the test hasn't finished running and the timeout has expired, we should set their state to 'Error'
                if (testDesc.TestState != TestState.Passed && testDesc.TestState != TestState.Error
                    && testDesc.TestState != TestState.Failed && testDesc.TestState != TestState.Warning)
                {
                    testDesc.TestState = TestState.Error;
                    testDesc.ErrorDesc = Resources.GeneralTimeoutExpired;
                }

                // non-executed tests' group can be null, we should update it as well, otherwise in the report it won't be grouped accordingly
                if (testDesc.TestGroup == null)
                {
                    var currentFolder = targetTestSet.TestSetFolder as ITestSetFolder;
                    string folderName = string.Empty;

                    if (currentFolder != null)
                    {
                        folderName = currentFolder.Name.Replace(".", "_");
                    }

                    testDesc.TestGroup = string.Format(@"{0}\{1}", folderName, targetTestSet.Name).Replace(".", "_");
                }

                testDesc.TestPath = testPath + currentTest.TestName;

                ConsoleWriter.WriteLine(string.Format(Resources.AlmRunnerUpdateStateAfterAbort, testDesc.TestPath, prevState.ToString(), testDesc.TestState));

                UpdateCounters(testDesc, runDesc);
            }
        }

        /// <summary>
        /// Updates the runDesc run results by describing the non-existing test error as a testDesc
        /// </summary>
        /// <param name="runDesc">run results to be updated</param>
        /// <param name="activeTestDesc">the non-existing test's description</param>
        /// <param name="tsPath"></param>
        /// <param name="errMessage"></param>
		private void UpdateTestResultsIfTestErrorAppearedBeforeRun(ref TestSuiteRunResults runDesc, ref TestRunResults activeTestDesc, string tsPath, string errMessage)
        {
            runDesc.NumTests++;
            runDesc.TotalRunTime = TimeSpan.Zero;
            runDesc.NumErrors++;

            activeTestDesc.TestState = TestState.Error;
            activeTestDesc.TestPath = tsPath;
            int pos = tsPath.LastIndexOf(BackSlash_, StringComparison.Ordinal) + 1;
            activeTestDesc.TestName = tsPath.Substring(pos);
            activeTestDesc.ErrorDesc = errMessage;
            activeTestDesc.FatalErrors = 1;
            activeTestDesc.Runtime = TimeSpan.Zero;

            if (activeTestDesc.TestGroup == null)
            {
                activeTestDesc.TestGroup = tsPath;
            }

            runDesc.TestRuns.Add(activeTestDesc);
        }

        /// <summary>
        /// 
        /// </summary>
        /// <param name="currentTest"></param>
        /// <param name="executionStatus"></param>
        /// <param name="targetTestSet"></param>
        /// <param name="activeTestDesc"></param>
        /// <param name="runDesc"></param>
        /// <param name="testPath"></param>
        /// <param name="abortFilename"></param>
        private void SetTestResults(ref ITSTest currentTest, IExecutionStatus executionStatus, ITestSet targetTestSet, TestRunResults activeTestDesc, TestSuiteRunResults runDesc, string testPath, string abortFilename)
        {
            if (currentTest == null) throw new ArgumentNullException("Current test set is null.");

            if (activeTestDesc == null) throw new ArgumentNullException("The test run results are empty.");

            // write the status for each test
            for (var k = 1; k <= executionStatus.Count; ++k)
            {
                if (File.Exists(abortFilename))
                {
                    break;
                }
                TestExecStatus testExecStatusObj = executionStatus[k];
                currentTest = targetTestSet.TSTestFactory[testExecStatusObj.TSTestId];

                if (currentTest == null)
                {
                    ConsoleWriter.WriteLine(string.Format("currentTest is null for test.{0} after whole execution", k));
                    continue;
                }

                activeTestDesc = UpdateTestStatus(runDesc, targetTestSet, testExecStatusObj, false);
                UpdateCounters(activeTestDesc, runDesc);

                activeTestDesc.TestPath = testPath + currentTest.TestName;
            }
        }

        /// <summary>
        /// updates the test status in our list of tests
        /// </summary>
        /// <param name="runResults"></param>
        /// <param name="targetTestSet"></param>
        /// <param name="testExecStatusObj"></param>
        /// <param name="onlyUpdateState"></param>
        private TestRunResults UpdateTestStatus(TestSuiteRunResults runResults, ITestSet targetTestSet, TestExecStatus testExecStatusObj, bool onlyUpdateState)
        {
            TestRunResults qTest = null;
            ITSTest currentTest = null;
            try
            {
                //find the test for the given status object
                currentTest = targetTestSet.TSTestFactory[testExecStatusObj.TSTestId];

                //find the test in our list
                var testIndex = GetIndexOfTestIdentifiedByName(currentTest.Name, runResults);

                qTest = runResults.TestRuns[testIndex];
                if (qTest.TestType == TestType.Unknown)
                {
                    qTest.TestType = GetTestType(currentTest);
                }

                //update the state
                qTest.PrevTestState = qTest.TestState;
                qTest.TestState = GetTsStateFromQcState(testExecStatusObj);

                if (!onlyUpdateState)
                {
                    try
                    {
                        //duration and status are updated according to the run
                        qTest.Runtime = TimeSpan.FromSeconds(currentTest.LastRun.Field(RN_DURATION));
                    }
                    catch
                    {
                        //a problem getting duration, maybe the test isn't done yet - don't stop the flow..
                    }

                    switch (qTest.TestState)
                    {
                        case TestState.Failed:
                            qTest.FailureDesc = GenerateFailedLog(currentTest.LastRun);

                            if (qTest.FailureDesc.IsNullOrWhiteSpace())
                                qTest.FailureDesc = string.Format("{0} : {1}", testExecStatusObj.Status, testExecStatusObj.Message);
                            break;
                        case TestState.Error:
                            qTest.ErrorDesc = string.Format("{0} : {1}", testExecStatusObj.Status, testExecStatusObj.Message);
                            break;
                        case TestState.Warning:
                            qTest.HasWarnings = true;
                            break;
                        case TestState.Waiting:
                        case TestState.Running:
                        case TestState.NoRun:
                        case TestState.Passed:
                        case TestState.Unknown:
                        default:
                            break;
                    }

                    var runId = GetTestRunId(currentTest);
                    string linkStr = GetTestRunLink(runId);

                    string statusString = GetTsStateFromQcState(testExecStatusObj).ToString();
                    ConsoleWriter.WriteLine(string.Format(Resources.AlmRunnerTestStat, currentTest.Name, statusString, testExecStatusObj.Message, linkStr));
                    runResults.TestRuns[testIndex] = qTest;
                }
            }
            catch (Exception ex)
            {
                if (currentTest != null)
                    ConsoleWriter.WriteLine(string.Format(Resources.AlmRunnerErrorGettingStat, currentTest.Name, ex.Message));
            }

            return qTest;
        }

        /// <summary>
        /// Update run results description
        /// </summary>
        /// <param name="activeTestDesc"></param>
        /// <param name="runDesc"></param>
        /// <param name="scheduler"></param>
        /// <param name="targetTestSet"></param>
        /// <param name="currentTestSetInstances"></param>
        /// <param name="timeout"></param>
        /// <param name="executionStatus"></param>
        /// <param name="sw"></param>
        /// <param name="prevTest"></param>
        /// <param name="currentTest"></param>
        /// <param name="abortFilename"></param>
        private void UpdateTestsResultsDescription(
            ref TestRunResults activeTestDesc,
            TestSuiteRunResults runDesc,
            ITSScheduler scheduler,
            ITestSet targetTestSet,
            string currentTestSetInstances,
            double timeout,
            IExecutionStatus executionStatus,
            Stopwatch sw,
            ref ITSTest prevTest,
            ref ITSTest currentTest,
            string abortFilename,
            string testPath)
        {
            var tsExecutionFinished = false;

            while (!tsExecutionFinished && (timeout == -1 || sw.Elapsed.TotalSeconds < timeout))
            {
                executionStatus.RefreshExecStatusInfo(currentTestSetInstances, true);
                tsExecutionFinished = executionStatus.Finished;

                if (File.Exists(abortFilename))
                {
                    break;
                }
                for (var j = 1; j <= executionStatus.Count; ++j)
                {
                    try
                    {
                        ITestExecStatus baseTestExecObj = executionStatus[j];
                        TestExecStatus testExecStatusObj = (TestExecStatus)baseTestExecObj;

                        if (testExecStatusObj == null)
                        {
                            Console.WriteLine("testExecStatusObj is null");
                            continue;
                        }
                        else
                        {
                            currentTest = targetTestSet.TSTestFactory[testExecStatusObj.TSTestId];
                        }
                        if (currentTest == null)
                        {
                            ConsoleWriter.WriteLine(string.Format("currentTest is null for test.{0} during execution", j));
                            continue;
                        }

                        activeTestDesc = UpdateTestStatus(runDesc, targetTestSet, testExecStatusObj, true);

                        if (activeTestDesc != null && activeTestDesc.PrevTestState != activeTestDesc.TestState)
                        {
                            TestState testState = activeTestDesc.TestState;
                            if (testState == TestState.Running)
                            {
                                int testIndex = GetIndexOfTestIdentifiedByName(currentTest.Name, runDesc);
                                if (testIndex == -1)
                                {
                                    Console.WriteLine("No test index exist for this test");
                                }
                                int prevRunId = GetTestRunId(currentTest);
                                if (prevRunId == -1)
                                {
                                    Console.WriteLine("No test runs exist for this test");
                                    continue;
                                }
                                runDesc.TestRuns[testIndex].PrevRunId = prevRunId;

                                //starting new test
                                prevTest = currentTest;
                                //assign the new test the console writer so it will gather the output

                                ConsoleWriter.ActiveTestRun = runDesc.TestRuns[testIndex];

                                ConsoleWriter.WriteLineWithTime(string.Format("Running: {0}", currentTest.Name));
                                activeTestDesc.TestName = currentTest.Name;
                                //tell user that the test is running
                                ConsoleWriter.WriteLineWithTime(string.Format("Running test: {0}, Test id: {1}, Test instance id: {2}", activeTestDesc.TestName, testExecStatusObj.TestId, testExecStatusObj.TSTestId));

                                //start timing the new test run
                                string folderName = string.Empty;

                                ITestSetFolder folder = targetTestSet.TestSetFolder as ITestSetFolder;
                                if (folder != null)
                                    folderName = folder.Name.Replace(".", "_");

                                //the test group is it's test set. (dots are problematic since jenkins parses them as separators between package and class)
                                activeTestDesc.TestGroup = string.Format(@"{0}\{1}", folderName, targetTestSet.Name).Replace(".", "_");
                            }

                            TestState execState = GetTsStateFromQcState(testExecStatusObj);

                            if (execState == TestState.Running)
                            {
                                ConsoleWriter.WriteLine(string.Format(Resources.AlmRunnerStat, activeTestDesc.TestName, testExecStatusObj.TSTestId, execState));
                            }
                            else if (execState != TestState.Waiting)
                            {
                                ConsoleWriter.WriteLine(string.Format(Resources.AlmRunnerStatWithMessage, activeTestDesc.TestName, testExecStatusObj.TSTestId, execState, testExecStatusObj.Message));

                                if (execState != TestState.Unknown)
                                {
                                    WriteTestRunSummary(currentTest, testPath);
                                }
                            }

                            if (File.Exists(abortFilename))
                            {
                                scheduler.Stop(currentTestSetInstances);
                                //stop working
                                Environment.Exit((int)Launcher.ExitCodeEnum.Aborted);
                                break;
                            }
                        }
                        else
                        {
                            continue;
                        }
                    }
                    catch (InvalidCastException ex)
                    {
                        Console.WriteLine("Conversion failed: " + ex.Message);
                    }
                }

                //wait 0.2 seconds
                Thread.Sleep(200);

                //check for abortion
                if (File.Exists(abortFilename))
                {
                    _isRunCancelled = true;

                    ConsoleWriter.WriteLine(Resources.GeneralStopAborted);

                    //stop all test instances in this testSet.
                    scheduler.Stop(currentTestSetInstances);

                    ConsoleWriter.WriteLine(Resources.GeneralAbortedByUser);

                    //stop working 
                    Environment.Exit((int)Launcher.ExitCodeEnum.Aborted);
                }

                if (sw.Elapsed.TotalSeconds >= timeout && timeout != -1)
                {
                    // setting the flag ensures that we will recall later, that the currently scheduled tests are aborted because of the timeout
                    _isRunCancelled = true;
                }
            }
        }

        /// <summary>
        /// gets a link string for the test run in Qc
        /// </summary>
        /// <param name="runId"></param>
        /// <returns></returns>
        private string GetTestRunLink(int runId)
        {
            if (CheckIsOldQc())
            {
                return string.Empty;
            }

            var mQcServer = MQcServer.Trim();
            var prefix = mQcServer.StartsWith("https://", StringComparison.OrdinalIgnoreCase) ? "tds" : "td";
            mQcServer = Regex.Replace(mQcServer, "^http[s]?://", string.Empty, RegexOptions.IgnoreCase);

            if (!mQcServer.EndsWith("/"))
            {
                mQcServer += "/";
            }
            return string.Format("{0}://{1}.{2}.{3}TestRunsModule-00000000090859589?EntityType=IRun&EntityID={4}", prefix, MQcProject, MQcDomain, mQcServer, runId);
        }

        /// <summary>
        /// gets the runId for the given test
        /// </summary>
        /// <param name="currentTest">a test instance</param>
        /// <returns>the run id</returns>
        private static int GetTestRunId(ITSTest currentTest)
        {
            int runId = -1;

            if (currentTest == null) return runId;
            if (currentTest.LastRun != null)
            {
                IRun lastRun = currentTest.LastRun as IRun;
                runId = lastRun.ID;
                return runId;
            }

            return runId;
        }

        /// <summary>
        /// writes a summary of the test run after it's over
        /// </summary>
        /// <param name="prevTest"></param>
        private void WriteTestRunSummary(ITSTest prevTest, string testPath)
        {
            try
            {
                if (TdConnection != null)
                {
                    _tdConnection.KeepConnection = true;
                }
                else
                {
                    _tdConnectionOld.KeepConnection = true;
                }

                int runId = GetTestRunId(prevTest);

                string stepsString = GetTestStepsDescFromQc(prevTest);

                if (stepsString.IsNullOrWhiteSpace() && ConsoleWriter.ActiveTestRun.TestState != TestState.Error)
                    stepsString = GetTestRunLog(prevTest);

                if (!stepsString.IsNullOrWhiteSpace())
                    ConsoleWriter.WriteLine(stepsString);

                string linkStr = GetTestRunLink(runId);

                if (linkStr == string.Empty)
                {
                    Console.WriteLine(Resources.OldVersionOfQC);
                }
                else
                {
                    ConsoleWriter.WriteLine("\n" + string.Format(Resources.AlmRunnerDisplayLink,
                        "\n" + linkStr + "\n"));
                }

                // get the path here...
                ConsoleWriter.WriteLineWithTime(Resources.AlmRunnerTestCompleteCaption + " "
                                                + "\"" + testPath + "\\" + prevTest.Name + "\", "
                                                + Resources.AlmRunnerRunIdCaption + " " + runId
                                                + "\n-------------------------------------------------------------------------------------------------------");
            }
            catch (Exception ex)
            {
                string errorMessage = string.Format("{0}: {1}", ex.GetType().FullName, ex.Message);
                Console.WriteLine(errorMessage);
            }
        }

        /// <summary>
        /// Writes a summary of the test run after it's over
        /// </summary>
        private string GetTestInstancesString(ITestSet set)
        {
            var retVal = string.Empty;
            try
            {
                TSTestFactory factory = set.TSTestFactory;
                IList list = factory.NewList(string.Empty);

                if (list == null)
                    return string.Empty;
                retVal = string.Join(",", list.Cast<ITSTest>().Select(t => t.ID as string));
            }
            catch (Exception ex)
            {
                Console.WriteLine(ex.Message);
            }
            return retVal;
        }


        /// <summary>
        /// Update test run summary
        /// </summary>
        /// <param name="test"></param>
        /// <param name="testSuite"></param>
        private void UpdateCounters(TestRunResults test, TestSuiteRunResults testSuite)
        {
            if (!test.TestState.In(TestState.Running, TestState.Waiting, TestState.Unknown))
                ++testSuite.NumTests;

            switch (test.TestState)
            {
                case TestState.Failed:
                    ++testSuite.NumFailures;
                    break;
                case TestState.Error:
                    ++testSuite.NumErrors;
                    break;
                case TestState.Warning:
                    ++testSuite.NumWarnings;
                    break;
            }
        }

        /// <summary>
        /// translate the qc states into a state enum
        /// </summary>
        /// <param name="qcTestStatus"></param>
        /// <returns></returns>
        private TestState GetTsStateFromQcState(TestExecStatus qcTestStatus)
        {
            if (TdConnection == null && TdConnectionOld == null)
            {
                return TestState.Failed;
            }

            if (qcTestStatus == null)
                return TestState.Unknown;

            switch (qcTestStatus.Status)
            {
                case WAITING:
                    return TestState.Waiting;
                case ERROR:
                    return TestState.Error;
                case NO_RUN:
                    return TestState.NoRun;
                case RUNNING:
                case CONNECTING:
                    return TestState.Running;
                case SUCCESS:
                case FINISHED:
                case FINISHED_PASSED:
                    {
                        if (qcTestStatus.Message.Contains(QC_WARNING_TEXT))
                        {
                            return TestState.Warning;
                        }

                        return TestState.Passed;
                    }
                case FINISHED_FAILED:
                    return TestState.Failed;
            }
            return TestState.Unknown;
        }

        // ------------------------- Logs -----------------------------

        /// <summary>
        /// Returns a description of the failure
        /// </summary>
        /// <param name="pTest"></param>
        /// <returns></returns>
        private string GenerateFailedLog(IRun pTest)
        {
            try
            {
                var sf = pTest.StepFactory as StepFactory;
                if (sf == null)
                    return string.Empty;

                var stepList = sf.NewList(string.Empty) as IList;
                if (stepList == null)
                    return string.Empty;

                var failedMsg = new StringBuilder();

                //loop on each step in the steps
                foreach (IStep s in stepList)
                {
                    if (s.Status == "Failed")
                        failedMsg.AppendLine(s[ST_DESCRIPTION]);
                }
                return failedMsg.ToString();
            }
            catch (Exception ex)
            {
                Console.WriteLine(ex.Message);
                return string.Empty;
            }
        }

        /// <summary>
        /// retrieves the run logs for the test when the steps are not reported to Qc (like in ST)
        /// </summary>
        /// <param name="currentTest"></param>
        /// <returns>the test run log</returns>
        private string GetTestRunLog(ITSTest currentTest)
        {
            const string testLog = "log\\vtd_user.log";

            IRun lastRun = currentTest.LastRun as IRun;
            string retVal = string.Empty;
            if (lastRun != null)
            {
                try
                {
                    var storage = lastRun.ExtendedStorage as IExtendedStorage;
                    if (storage != null)
                    {
                        bool wasFatalError;
                        List list;
                        var path = storage.LoadEx(testLog, true, out list, out wasFatalError);
                        string logPath = Path.Combine(path, testLog);

                        if (File.Exists(logPath))
                        {
                            retVal = File.ReadAllText(logPath).Trim();
                        }
                    }
                }
                catch (Exception ex)
                {
                    retVal = string.Empty;
                    Console.WriteLine(ex.Message);
                }
            }
            retVal = ConsoleWriter.FilterXmlProblematicChars(retVal);
            return retVal;
        }

        public void Dispose(bool managed)
        {
            //Console.WriteLine("Dispose ALM connection");
            if (Connected)
            {
                if (TdConnection != null)
                {
                    _tdConnection.Disconnect();
                    Marshal.ReleaseComObject(_tdConnection);
                }
                else
                {
                    _tdConnectionOld.Disconnect();
                    Marshal.ReleaseComObject(_tdConnectionOld);
                }
            }
        }

        public override void Dispose()
        {
            Dispose(true);
            GC.SuppressFinalize(this);
        }
    }

    public enum QcRunMode
    {
        RUN_LOCAL,
        RUN_REMOTE,
        RUN_PLANNED_HOST
    }
}