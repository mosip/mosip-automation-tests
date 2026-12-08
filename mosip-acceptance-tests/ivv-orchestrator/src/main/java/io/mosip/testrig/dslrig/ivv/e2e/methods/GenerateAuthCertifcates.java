package io.mosip.testrig.dslrig.ivv.e2e.methods;

import java.lang.reflect.Field;

import org.apache.log4j.Level;
import org.apache.log4j.Logger;
import org.json.JSONObject;
import org.testng.Reporter;
import io.mosip.testrig.apirig.testrunner.BaseTestCase;
import io.mosip.testrig.apirig.utils.AdminTestUtil;
import io.mosip.testrig.apirig.utils.CertificateGenerationUtil;
import io.mosip.testrig.apirig.utils.KeyCloakUserAndAPIKeyGeneration;
import io.mosip.testrig.apirig.utils.MispPartnerAndLicenseKeyGeneration;
import io.mosip.testrig.apirig.utils.PartnerRegistration;
import io.mosip.testrig.apirig.utils.RestAssuredPrettyLogger;
import io.mosip.testrig.dslrig.ivv.core.base.StepInterface;
import io.mosip.testrig.dslrig.ivv.core.exceptions.RigInternalError;
import io.mosip.testrig.dslrig.ivv.orchestrator.BaseTestCaseUtil;
import io.mosip.testrig.dslrig.ivv.orchestrator.dslConfigManager;

public class GenerateAuthCertifcates extends BaseTestCaseUtil implements StepInterface {
	static Logger logger = Logger.getLogger(GenerateAuthCertifcates.class);
	PartnerRegistration partnerRegistration = new PartnerRegistration();

	static {
		if (dslConfigManager.IsDebugEnabled())
			logger.setLevel(Level.ALL);
		else
			logger.setLevel(Level.ERROR);
	}

	@Override
	public void run() throws RigInternalError {
		setDslReportCapture(true);
		try {
			generateAuthenticationCertificates();
		} finally {
			setDslReportCapture(false);
		}
	}

	private void setDslReportCapture(boolean enabled) {
		String methodName = enabled ? "startDslReportCapture" : "stopDslReportCapture";
		try {
			RestAssuredPrettyLogger.class.getMethod(methodName).invoke(null);
		} catch (ReflectiveOperationException e) {
			throw new IllegalStateException(
					"apitest-commons 1.8.0-SNAPSHOT with DSL API report capture is required", e);
		}
	}

	private void generateAuthenticationCertificates() {
		useFreshPartnerIds();
		runReportedOperation("Delete onboarded partners from the previous run",
				DeleteCertificatesAndOnboardingPartners::deleteOnboardedPartners);
		runReportedOperation("Delete existing authentication certificates",
				PartnerRegistration::deleteCertificates);
		runReportedOperation("Generate authentication certificate thumbprints",
				CertificateGenerationUtil::getThumbprints);
		runReportedOperation("Create and publish authentication policy",
				AdminTestUtil::createAndPublishPolicy);

		runReportedOperation("Generate authentication partner key",
				this::generateAuthenticationPartnerKey);

		runReportedOperation("Create and publish eKYC policy",
				AdminTestUtil::createAndPublishPolicyForKyc);
		runReportedOperation("Generate eKYC partner key",
				this::generateEkycPartnerKey);

		String uriPartsforkyc[] = kycPartnerKeyUrl.split("/");
		kycPartnerId = uriPartsforkyc[uriPartsforkyc.length - 2];
		partnerKeyUrl = PartnerRegistration.partnerKeyUrl;
		String uriParts[] = PartnerRegistration.partnerKeyUrl.split("/");
		partnerId = uriParts[uriParts.length - 2];
		logger.info(partnerKeyUrl);
	}

	/**
	 * Partner ids are stable per module. A later run gets PMS_PRT_051 with
	 * {@code response: null}, and PartnerRegistration casts that null.
	 * Treat that as already registered and still upload certificates and keys.
	 */
	private void useFreshPartnerIds() {
		String suffix = String.valueOf(System.currentTimeMillis());
		String module = BaseTestCase.currentModule == null ? "dsl" : BaseTestCase.currentModule;
		String auth = module + "_pid_" + suffix;
		String ekyc = module + "_ekyc_pid_" + suffix;
		String device = module + "_device_pid_" + suffix;
		String ftm = module + "_ftm_pid_" + suffix;
		PartnerRegistration.partnerId = auth;
		PartnerRegistration.organizationName = auth;
		PartnerRegistration.ekycPartnerId = ekyc;
		PartnerRegistration.ekycOrganizationName = ekyc;
		PartnerRegistration.deviceOrganizationName = device;
		PartnerRegistration.ftmOrganizationName = ftm;
		setPartnerField(PartnerRegistration.class, "emailId", "mosip_1" + suffix + "@gmail.com");
		setPartnerField(PartnerRegistration.class, "emailId2", "mosip_2" + suffix + "@gmail.com");
		setPartnerField(PartnerRegistration.class, "emailId3", "mosip_3" + suffix + "@gmail.com");
		setPartnerField(PartnerRegistration.class, "emailIdForKyc", "mosip_4" + suffix + "@gmail.com");
		setPartnerField(KeyCloakUserAndAPIKeyGeneration.class, "partnerId", auth);
		setPartnerField(KeyCloakUserAndAPIKeyGeneration.class, "ekycPartnerId", ekyc);
		setPartnerField(KeyCloakUserAndAPIKeyGeneration.class, "emailId", "mosip_1" + suffix + "@gmail.com");
		setPartnerField(KeyCloakUserAndAPIKeyGeneration.class, "emailIdForKyc", "mosip_4" + suffix + "@gmail.com");
	}

	private void setPartnerField(Class<?> type, String name, String value) {
		try {
			Field field = type.getDeclaredField(name);
			field.setAccessible(true);
			field.set(null, value);
		} catch (ReflectiveOperationException e) {
			throw new IllegalStateException("Could not set " + type.getSimpleName() + "." + name, e);
		}
	}

	private void generateAuthenticationPartnerKey() {
		registerIgnoringExisting(() -> PartnerRegistration.partnerGeneration());
		uploadAuthCertificates();
		registerProvider(PartnerRegistration::ftmGeneration, this::uploadFtmCertificates);
		registerProvider(PartnerRegistration::deviceGeneration, this::uploadDeviceCertificates);
		PartnerRegistration.apiKey = KeyCloakUserAndAPIKeyGeneration.createKCUserAndGetAPIKey();
		PartnerRegistration.mispLicKey = MispPartnerAndLicenseKeyGeneration
				.getAndUploadCertificatesAndGenerateMispLicKey();
		if (PartnerRegistration.apiKey == null || PartnerRegistration.apiKey.isEmpty()
				|| PartnerRegistration.mispLicKey == null || PartnerRegistration.mispLicKey.isEmpty()) {
			throw new IllegalStateException("Failed to generate API key and MISP Lic key");
		}
		PartnerRegistration.partnerKeyUrl = PartnerRegistration.mispLicKey + "/" + PartnerRegistration.partnerId + "/"
				+ PartnerRegistration.apiKey;
		partnerKeyUrl = PartnerRegistration.partnerKeyUrl;
		logger.info(partnerKeyUrl);
	}

	private void generateEkycPartnerKey() {
		registerIgnoringExisting(() -> PartnerRegistration.partnerKycGeneration());
		uploadEkycCertificates();
		PartnerRegistration.kycApiKey = KeyCloakUserAndAPIKeyGeneration.createKCUserAndGetAPIKeyForKyc();
		if (PartnerRegistration.kycApiKey == null || PartnerRegistration.kycApiKey.isEmpty()
				|| PartnerRegistration.mispLicKey == null || PartnerRegistration.mispLicKey.isEmpty()) {
			throw new IllegalStateException("Failed to generate eKYC API key and MISP Lic key");
		}
		kycPartnerKeyUrl = PartnerRegistration.mispLicKey + "/" + PartnerRegistration.ekycPartnerId + "/"
				+ PartnerRegistration.kycApiKey;
		PartnerRegistration.ekycPartnerKeyUrl = kycPartnerKeyUrl;
		logger.info(kycPartnerKeyUrl);
	}

	private void registerIgnoringExisting(Runnable register) {
		try {
			register.run();
		} catch (ClassCastException existingPartner) {
			logger.info("Partner already registered, continuing certificate upload: "
					+ existingPartner.getMessage());
		}
	}

	private void registerProvider(Runnable registerAndUpload, Runnable uploadOnly) {
		try {
			registerAndUpload.run();
		} catch (ClassCastException existingPartner) {
			logger.info("Provider partner already registered, uploading certificates: "
					+ existingPartner.getMessage());
			uploadOnly.run();
		}
	}

	private void uploadFtmCertificates() {
		uploadProviderCertificates(PartnerRegistration.ftmOrganizationName, "FTM");
	}

	private void uploadDeviceCertificates() {
		uploadProviderCertificates(PartnerRegistration.deviceOrganizationName, "DEVICE");
	}

	private void uploadProviderCertificates(String organizationName, String domain) {
		JSONObject certificateValue = PartnerRegistration.getDeviceCertificates(organizationName, domain);
		PartnerRegistration.uploadCACertificate(certificateValue.getString("caCertificate"), domain);
		PartnerRegistration.uploadIntermediateCertificate(certificateValue.getString("interCertificate"), domain);
		JSONObject signed = PartnerRegistration.uploadPartnerCertificate(
				certificateValue.getString("partnerCertificate"), domain, organizationName);
		PartnerRegistration.uploadSignedCertificate(signed.getString("signedCertificateData"), domain,
				organizationName, true);
	}

	private void uploadAuthCertificates() {
		JSONObject certificateValue = PartnerRegistration.getCertificates(PartnerRegistration.partnerId,
				"RELYING_PARTY");
		PartnerRegistration.uploadCACertificate(certificateValue.getString("caCertificate"), "Auth");
		PartnerRegistration.uploadIntermediateCertificate(certificateValue.getString("interCertificate"), "Auth");
		JSONObject signed = PartnerRegistration.uploadPartnerCertificate(
				certificateValue.getString("partnerCertificate"), "Auth", PartnerRegistration.partnerId);
		PartnerRegistration.uploadSignedCertificate(signed.getString("signedCertificateData"), "RELYING_PARTY",
				PartnerRegistration.partnerId, true);
	}

	private void uploadEkycCertificates() {
		JSONObject certificateValue = PartnerRegistration.getCertificates(PartnerRegistration.ekycPartnerId, "EKYC");
		PartnerRegistration.uploadCACertificate(certificateValue.getString("caCertificate"), "Auth");
		PartnerRegistration.uploadIntermediateCertificate(certificateValue.getString("interCertificate"), "Auth");
		JSONObject signed = PartnerRegistration.uploadPartnerCertificate(
				certificateValue.getString("partnerCertificate"), "Auth", PartnerRegistration.ekycPartnerId);
		PartnerRegistration.uploadSignedCertificate(signed.getString("signedCertificateData"), "EKYC",
				PartnerRegistration.ekycPartnerId, true);
	}

	private void runReportedOperation(String operation, Runnable action) {
		report(operation + " - running", false);
		try {
			action.run();
			report(operation + " - passed", false);
		} catch (RuntimeException | Error e) {
			report(operation + " - failed: " + rootCauseMessage(e), true);
			throw e;
		}
	}

	private void report(String message, boolean failed) {
		Reporter.log((failed ? "<span style='color:red; font-weight:bold;'>" : "<span>")
				+ message + "</span><br>", true);
		if (extentInstance != null) {
			if (failed) {
				extentInstance.fail(message);
			} else {
				extentInstance.info(message);
			}
		}
	}

	private static String rootCauseMessage(Throwable throwable) {
		Throwable root = throwable;
		while (root.getCause() != null) {
			root = root.getCause();
		}
		return root.getMessage() != null ? root.getMessage() : root.getClass().getSimpleName();
	}
}
