package io.mosip.testrig.dslrig.ivv.e2e.methods;

import java.util.List;

import org.apache.log4j.Level;
import org.apache.log4j.Logger;
import org.testng.Reporter;

import io.mosip.testrig.dslrig.ivv.core.base.StepInterface;
import io.mosip.testrig.dslrig.ivv.core.exceptions.RigInternalError;
import io.mosip.testrig.dslrig.ivv.e2e.constant.E2EConstants;
import io.mosip.testrig.dslrig.ivv.orchestrator.BaseTestCaseUtil;
import io.mosip.testrig.dslrig.ivv.orchestrator.S3Adapter;
import io.mosip.testrig.dslrig.ivv.orchestrator.dslConfigManager;

/**
 * Asserts the registration's packet-manager objects are present or absent.
 * Keys follow the same layout as {@link RenamePacketObjects}:
 * {@code <rid>/REGISTRATION_CLIENT/<process>/}.
 */
public class VerifyPacketManagerObjects extends BaseTestCaseUtil implements StepInterface {

	private static final Logger logger = Logger.getLogger(VerifyPacketManagerObjects.class);

	static {
		if (dslConfigManager.IsDebugEnabled())
			logger.setLevel(Level.ALL);
		else
			logger.setLevel(Level.ERROR);
	}

	@Override
	public void run() throws RigInternalError {
		if (step.getParameters() == null || step.getParameters().size() < 3) {
			this.hasError = true;
			throw new RigInternalError(
					"verify packet manager objects needs registration ID, packet process, and expectation present or absent");
		}
		String rid = resolveScenarioVariable(step.getParameters().get(0));
		String process = step.getParameters().get(1) == null ? "" : step.getParameters().get(1).trim();
		String expectation = step.getParameters().get(2) == null ? "" : step.getParameters().get(2).trim();
		if (rid == null || rid.isBlank() || rid.startsWith("$$")) {
			this.hasError = true;
			throw new RigInternalError("Registration ID is missing for verify packet manager objects");
		}
		if (process.isBlank()) {
			this.hasError = true;
			throw new RigInternalError("Packet process is missing for verify packet manager objects");
		}
		boolean expectPresent;
		if ("present".equalsIgnoreCase(expectation)) {
			expectPresent = true;
		} else if ("absent".equalsIgnoreCase(expectation)) {
			expectPresent = false;
		} else {
			this.hasError = true;
			throw new RigInternalError("expectation must be present or absent, got: " + expectation);
		}

		String bucket = dslConfigManager.getMinioBucket();
		if (bucket == null || bucket.isBlank()) {
			this.hasError = true;
			throw new RigInternalError("Missing dsl.properties value for minio-bucket");
		}
		bucket = bucket.trim();
		String prefix = S3Adapter.getName(rid, E2EConstants.SOURCE, process, "");
		S3Adapter minio = new S3Adapter();
		List<String> keys = minio.listObjectKeys(bucket, prefix);
		String found = "Packet manager objects under " + bucket + "/" + prefix + ": " + keys;
		logger.info(found);
		Reporter.log(found, true);
		boolean hasObjects = keys != null && !keys.isEmpty();
		if (expectPresent && !hasObjects) {
			this.hasError = true;
			throw new RigInternalError("Expected packet manager objects for " + rid + " under " + prefix);
		}
		if (!expectPresent && hasObjects) {
			this.hasError = true;
			throw new RigInternalError("Expected packet manager objects to be removed for " + rid + " under " + prefix
					+ " but found " + keys);
		}
	}
}
