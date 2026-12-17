package io.mosip.testrig.dslrig.dataprovider.biometric;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.nio.file.Path;

import org.junit.Test;

public class DeviceCertStoreTest {

	@Test
	public void keystoreDirStaysUnderResolvedBase() {
		Path dir = DeviceCertStore.keystoreDir("api-internal.dev3.mosip.net");
		assertEquals("api-internal.dev3.mosip.net", dir.getFileName().toString());
		assertTrue(dir.startsWith(DeviceCertStore.baseDir()));
	}

	@Test(expected = IllegalArgumentException.class)
	public void rejectsPathTraversal() {
		DeviceCertStore.keystoreDir("../etc");
	}
}
