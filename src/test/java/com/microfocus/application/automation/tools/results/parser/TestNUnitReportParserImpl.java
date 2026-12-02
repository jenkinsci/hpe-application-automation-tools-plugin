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
package com.microfocus.application.automation.tools.results.parser;

import java.io.InputStream;
import java.util.List;

import com.microfocus.application.automation.tools.results.parser.nunit.NUnitReportParserImpl;
import com.microfocus.application.automation.tools.results.parser.nunit.ObjectFactory;
import com.microfocus.application.automation.tools.results.parser.nunit.ResultType;
import com.microfocus.application.automation.tools.results.service.almentities.AlmTestSet;
import jakarta.xml.bind.JAXBContext;
import org.junit.Assert;
import org.junit.Test;

@SuppressWarnings({"squid:S2699","squid:S3658"})
public class TestNUnitReportParserImpl {

	//@Test
	public void testParseTestSets() throws Exception{
		InputStream in = TestNUnitReportParserImpl.class.getResourceAsStream("NUnitReport.xml");
		NUnitReportParserImpl parser = new NUnitReportParserImpl();
		List<AlmTestSet> testsets = parser.parseTestSets(in, "NUnit", "Selenium");
		Assert.assertEquals(1, testsets.size());
		Assert.assertEquals("NUnit_Test1.dll_ExampleTestOfNUnit", testsets.get(0).getName());
	}

	@Test
	public void testFactoryPreservesLegacySignaturesAndJakartaDeclarations() throws Exception {
		ObjectFactory factory = new ObjectFactory();
		ResultType results = new ResultType();
		Assert.assertEquals(javax.xml.bind.JAXBElement.class, factory.createMessage("message").getClass());
		Assert.assertEquals(javax.xml.bind.JAXBElement.class, factory.createTestResults(results).getClass());
		Assert.assertEquals(javax.xml.bind.JAXBElement.class, factory.createStackTrace("trace").getClass());
		Assert.assertEquals("message", factory.createJakartaMessage("message").getName().getLocalPart());
		Assert.assertEquals("test-results", factory.createJakartaTestResults(results).getName().getLocalPart());
		Assert.assertEquals("stack-trace", factory.createJakartaStackTrace("trace").getName().getLocalPart());
		Assert.assertNotNull(JAXBContext.newInstance(ObjectFactory.class));
	}

}
