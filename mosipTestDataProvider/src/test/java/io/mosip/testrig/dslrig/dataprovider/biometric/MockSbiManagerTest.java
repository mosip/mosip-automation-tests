package io.mosip.testrig.dslrig.dataprovider.biometric;

import static org.junit.Assert.assertTrue;

import java.net.InetSocketAddress;
import java.net.ServerSocket;

import org.junit.After;
import org.junit.Test;

public class MockSbiManagerTest {

	@After
	public void tearDown() {
		MockSbiManager.stopAllSBI();
	}

	@Test
	public void startStopReleasesPortWithoutLeakingBind() throws Exception {
		String context = "mock-sbi-manager-test";
		int port = MockSbiManager.startSBI(context, "Registration", "Biometric Device", System.getProperty("java.io.tmpdir"));
		assertTrue(port >= 4501 && port <= 4600);

		MockSbiManager.stopSBI(context);

		try (ServerSocket probe = new ServerSocket()) {
			probe.setReuseAddress(true);
			probe.bind(new InetSocketAddress("127.0.0.1", port));
			assertTrue(probe.isBound());
		}
	}
}
