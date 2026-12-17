package io.mosip.testrig.dslrig.dataprovider.biometric;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

/**
 * Resolves the mock-SBI device PKCS#12 directory.
 *
 * <p>Kubernetes packet-creator pods lose {@code /tmp} on container restart.
 * When the PVC mount is present, certs are stored under
 * {@code <mount>/device-certs/<db-server>} so a restart does not wipe the
 * partner keystore mid-suite.
 */
public final class DeviceCertStore {

	static final String DEVICE_CERTS_DIR = "device-certs";

	private DeviceCertStore() {
	}

	public static Path keystoreDir(String dbServer) {
		if (dbServer == null || dbServer.isBlank()) {
			throw new IllegalArgumentException("db-server is required");
		}
		String trimmed = dbServer.trim();
		if (trimmed.contains("..") || trimmed.contains("/") || trimmed.contains("\\")) {
			throw new IllegalArgumentException("Invalid db-server value");
		}
		Path dir = baseDir().resolve(trimmed).normalize();
		if (!dir.startsWith(baseDir())) {
			throw new IllegalArgumentException("Invalid db-server value");
		}
		try {
			Files.createDirectories(dir);
		} catch (Exception e) {
			throw new IllegalArgumentException("Unable to create device cert directory " + dir, e);
		}
		return dir;
	}

	public static Path baseDir() {
		Path persistent = persistentBaseDir();
		if (persistent != null) {
			return persistent;
		}
		return Paths.get(System.getProperty("java.io.tmpdir")).toAbsolutePath().normalize();
	}

	private static Path persistentBaseDir() {
		String mountPath = firstNonBlank(System.getenv("mountPath"), System.getProperty("mosip.packetcreator.mountPath"));
		if (mountPath != null) {
			Path mount = Paths.get(mountPath).toAbsolutePath().normalize();
			return mount.resolve(DEVICE_CERTS_DIR);
		}
		Path defaultMount = Paths.get("/home/mosip/mountvolume");
		if (Files.isDirectory(defaultMount)) {
			return defaultMount.resolve(DEVICE_CERTS_DIR);
		}
		return null;
	}

	private static String firstNonBlank(String first, String second) {
		if (first != null && !first.isBlank()) {
			return first.trim();
		}
		if (second != null && !second.isBlank()) {
			return second.trim();
		}
		return null;
	}
}
