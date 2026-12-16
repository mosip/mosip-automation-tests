package io.mosip.testrig.dslrig.dataprovider.biometric;

import java.util.ArrayList;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import io.mosip.mock.sbi.SBIConstant;

/**
 * Context-scoped mock SBI lifecycle used by packet-creator biometric capture.
 */
public final class MockSbiManager {

	private static final Logger LOGGER = LoggerFactory.getLogger(MockSbiManager.class);
	private static final Map<String, PacketCreatorMockSbiService> LOCAL_STORE = new ConcurrentHashMap<>();
	private static final long START_WAIT_MS = 10_000L;

	private MockSbiManager() {
	}

	public static int startSBI(String context, String purpose, String biometricType, String keystorePath)
			throws Exception {
		PacketCreatorMockSbiService mockService = startOrReuse(context, purpose, biometricType, keystorePath);

		long deadline = System.currentTimeMillis() + START_WAIT_MS;
		while (!mockService.isStopped() && mockService.getServerPort() == 0
				&& System.currentTimeMillis() < deadline) {
			Thread.sleep(20L);
		}
		if (mockService.isStopped() || mockService.getServerPort() == 0) {
			stopSBI(context);
			throw new Exception("Failed to start SBI or no port available to start SBI");
		}
		LOGGER.info("{} context - Started the socket on this port {}", context, mockService.getServerPort());
		return mockService.getServerPort();
	}

	private static synchronized PacketCreatorMockSbiService startOrReuse(String context, String purpose,
			String biometricType, String keystorePath) {
		PacketCreatorMockSbiService mockService = LOCAL_STORE.get(context);
		if (mockService == null || mockService.isStopped()) {
			mockService = new PacketCreatorMockSbiService(purpose, biometricType, keystorePath,
					SBIConstant.MOSIP_BIOMETRIC_IMAGE_TYPE_JP2000);
			LOCAL_STORE.put(context, mockService);
			Thread thread = new Thread(mockService, "mock-sbi-" + context);
			thread.setDaemon(true);
			thread.start();
		}
		return mockService;
	}

	public static synchronized void stopSBI(String context) {
		PacketCreatorMockSbiService mockService = LOCAL_STORE.remove(context);
		if (mockService == null) {
			return;
		}
		try {
			mockService.setStopped(true);
			mockService.stop();
		} catch (Throwable t) {
			LOGGER.error("Error while stopping {} SBI", context, t);
		}
	}

	public static synchronized void stopAllSBI() {
		for (String context : new ArrayList<>(LOCAL_STORE.keySet())) {
			stopSBI(context);
		}
	}
}
