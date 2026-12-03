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

import com.microfocus.application.automation.tools.results.parser.mavensurefire.MavenSureFireReportParserImpl;
import com.microfocus.application.automation.tools.results.parser.mavensurefire.ObjectFactory;
import com.microfocus.application.automation.tools.results.service.almentities.AlmTestSet;
import jakarta.xml.bind.JAXBContext;
import org.junit.Assert;
import org.junit.Test;


public class TestMavenSureFireReportParserImpl {

	//@Test
	public void testParseTestSets()throws Exception {
		InputStream in = TestMavenSureFireReportParserImpl.class.getResourceAsStream("MAVENTEST-com.demoapp.demo.AppTest.xml");
		MavenSureFireReportParserImpl parser = new MavenSureFireReportParserImpl();
		List<AlmTestSet> testsets = parser.parseTestSets(in, "JUnit", "Maven");
		assert (testsets.size () == 1);
		AlmTestSet testset = testsets.get(0);
		Assert.assertEquals("com.demoapp.demo.AppTest", testset.getName());
	}

	@Test
	public void testFactoryPreservesLegacySignaturesAndJakartaDeclarations() throws Exception {
		ObjectFactory factory = new ObjectFactory();
		Assert.assertEquals(javax.xml.bind.JAXBElement.class, factory.createSystemOut("out").getClass());
		Assert.assertEquals(javax.xml.bind.JAXBElement.class, factory.createSkipped("skip").getClass());
		Assert.assertEquals(javax.xml.bind.JAXBElement.class, factory.createSystemErr("err").getClass());
		Assert.assertEquals("system-out", factory.createJakartaSystemOut("out").getName().getLocalPart());
		Assert.assertEquals("skipped", factory.createJakartaSkipped("skip").getName().getLocalPart());
		Assert.assertEquals("system-err", factory.createJakartaSystemErr("err").getName().getLocalPart());
		Assert.assertNotNull(JAXBContext.newInstance(ObjectFactory.class));
	}

}
