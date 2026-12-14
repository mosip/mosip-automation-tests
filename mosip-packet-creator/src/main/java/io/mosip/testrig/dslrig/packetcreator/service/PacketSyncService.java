package io.mosip.testrig.dslrig.packetcreator.service;

import java.io.File;
import java.io.FileReader;
import java.io.FileWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Hashtable;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Map.Entry;
import java.util.Properties;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.Semaphore;

import org.apache.commons.codec.binary.Base64;
import org.apache.commons.lang3.StringUtils;
import org.everit.json.schema.ValidationException;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;

import io.mosip.testrig.dslrig.dataprovider.NameProvider;
import io.mosip.testrig.dslrig.dataprovider.PacketTemplateProvider;
import io.mosip.testrig.dslrig.dataprovider.BiometricDataProvider;
import io.mosip.testrig.dslrig.dataprovider.ResidentDataProvider;
import io.mosip.testrig.dslrig.packetcreator.cache.PacketTemplateCache;
import io.mosip.testrig.dslrig.dataprovider.persona.PersonaBiometricsAssembler;
import io.mosip.testrig.dslrig.dataprovider.models.AppointmentModel;
import io.mosip.testrig.dslrig.dataprovider.models.AppointmentTimeSlotModel;
import io.mosip.testrig.dslrig.dataprovider.models.BiometricDataModel;
import io.mosip.testrig.dslrig.dataprovider.models.CenterDetailsModel;
import io.mosip.testrig.dslrig.dataprovider.models.DynamicFieldValueModel;
import io.mosip.testrig.dslrig.dataprovider.models.IrisDataModel;
import io.mosip.testrig.dslrig.dataprovider.models.MosipDocTypeModel;
import io.mosip.testrig.dslrig.dataprovider.models.MosipDocument;
import io.mosip.testrig.dslrig.dataprovider.models.MosipIDSchema;
import io.mosip.testrig.dslrig.dataprovider.models.MosipIndividualTypeModel;
import io.mosip.testrig.dslrig.dataprovider.models.Name;
import io.mosip.testrig.dslrig.dataprovider.models.ResidentModel;
import io.mosip.testrig.dslrig.dataprovider.models.mds.MDSDeviceCaptureModel;
import io.mosip.testrig.dslrig.dataprovider.models.mds.MDSRCaptureModel;
import io.mosip.testrig.dslrig.dataprovider.models.setup.MosipMachineModel;
import io.mosip.testrig.dslrig.dataprovider.preparation.MosipDataSetup;
import io.mosip.testrig.dslrig.dataprovider.preparation.MosipMasterData;
import io.mosip.testrig.dslrig.dataprovider.test.CreatePersona;
import io.mosip.testrig.dslrig.dataprovider.test.ResidentPreRegistration;
import io.mosip.testrig.dslrig.dataprovider.test.prereg.PreRegistrationSteps;
import io.mosip.testrig.dslrig.dataprovider.util.CommonUtil;
import io.mosip.testrig.dslrig.dataprovider.util.DataProviderConstants;
import io.mosip.testrig.dslrig.dataprovider.util.Gender;
import io.mosip.testrig.dslrig.dataprovider.util.ResidentAttribute;
import io.mosip.testrig.dslrig.dataprovider.util.RestClient;
import io.mosip.testrig.dslrig.dataprovider.variables.VariableManager;
import io.mosip.testrig.dslrig.packetcreator.dto.AppointmentDto;
import io.mosip.testrig.dslrig.packetcreator.dto.BioExceptionDto;
import io.mosip.testrig.dslrig.packetcreator.dto.MockABISExpectationsDto;
import io.mosip.testrig.dslrig.packetcreator.dto.PersonaRequestDto;
import io.mosip.testrig.dslrig.packetcreator.dto.PersonaRequestType;
import io.mosip.testrig.dslrig.packetcreator.dto.RidSyncReqResponseDTO;
import io.mosip.testrig.dslrig.packetcreator.dto.RidSyncRequestData;
import io.mosip.testrig.dslrig.packetcreator.dto.UpdatePersonaDto;
import io.mosip.testrig.dslrig.packetcreator.util.PersonaPathValidator;

@Service
public class PacketSyncService {

	private static final String UNDERSCORE = "_";
	private static final Logger logger = LoggerFactory.getLogger(PacketSyncService.class);

	// MDS (Mock Device Service) allocates ports in the range 4501–4506, giving a
	// hard limit of 6 concurrent biometric-generation sessions. A fair semaphore
	// here prevents port exhaustion when more than 6 template requests arrive
	// simultaneously: requests queue up and each waits for a slot rather than
	// failing with "Socket Not available / Failed to generate biometric via mds".
	private static final int MDS_MAX_CONCURRENT = Integer.getInteger("mds.max.concurrent", 6);
	private static final Semaphore MDS_SEMAPHORE = new Semaphore(MDS_MAX_CONCURRENT, true);
	private static final Queue<SlotEntry> slotQueue = new ConcurrentLinkedQueue<>();
	private static final long SLOT_EXPIRATION_TIME_MS = 24 * 60 * 60 * 1000;


	private static final String STATUS = "status";
	private static final String SUCCESS = "SUCCESS";
	private static final String RESPONSE = "response";
	private static final String REGISTRATIONID = "registrationId";
	private static final String MOSIP_TEST_REGCLIENT_CENTERID = "mosip.test.regclient.centerid";
	private static final String MOSIP_TEST_REGCLIENT_MACHINEID = "mosip.test.regclient.machineid";
	private static final String STATUS_SUCCESS = "{\"status\":\"Success\"}";
	private static final String MODALITY = "Modality : ";
	private static final String RESIDENTS_PREFIX = "residents_";

	@Autowired
	private APIRequestUtil apiRequestUtil;

	@Autowired
	private CryptoUtil cryptoUtil;

	@Autowired
	private PreregSyncService preregSyncService;

	@Autowired
	private ZipUtils zipUtils;

	private PacketMakerService packetMakerService;
	private PacketSyncService packetSyncService;

	@Autowired
	private ContextUtils contextUtils;

	@Autowired
	private PersonaPathValidator personaPathValidator;

	private ResidentModel loadPersona(String personaFilePath, String contextKey) throws IOException {
		Path safePath = personaPathValidator.validatePersonaFile(personaFilePath, contextKey);
		return ResidentModel.readPersona(safePath.toString());
	}

	private void persistPersona(ResidentModel persona, String personaFilePath, String contextKey) throws IOException {
		Path safePath = personaPathValidator.validatePersonaFileForWrite(personaFilePath, contextKey);
		CommonUtil.write(safePath, persona.toJSONString().getBytes(StandardCharsets.UTF_8));
	}

	@Value("${mosip.test.primary.langcode}")
	private String primaryLangCode;

	@Value("${mosip.test.packet.template.source:REGISTRATION_CLIENT}")
	private String src;

	@Value("${mosip.test.packet.syncapi}")
	private String syncapi;

	@Value("${mosip.test.packet.uploadapi}")
	private String uploadapi;

	@Value("${mosip.test.prereg.mapfile:Preregistration.properties}")
	private String preRegMapFile;

	@Value("${mosip.test.baseurl}")
	private String baseUrl;

	@Value("${mosip.version:1.2}")
	private String mosipVersion;

	@Value("${packetmanager.zip.datetime.pattern:yyyyMMddHHmmss}")
	private String zipDatetimePattern;

	@Value("${mosip.test.idrepo.idvidpath}")
	private String idvid;

	public PacketSyncService(@Lazy PacketSyncService packetSyncService, @Lazy PacketMakerService packetMakerService) {
		this.packetSyncService = packetSyncService;
		this.packetMakerService = packetMakerService;
	}

	void loadServerContextProperties(String contextKey) {

		if (contextKey != null && !contextKey.equals("")) {

			Properties props = contextUtils.loadServerContext(contextKey);
			props.forEach((k, v) -> {
				String key = k.toString().trim();
				String ns = VariableManager.NS_DEFAULT;

				if (!key.startsWith("mosip.test")) {

					VariableManager.setVariableValue(contextKey, key, v);
				}

			});
		}
	}

	public String generateResidentData(PersonaRequestDto residentRequestDto, String contextKey) throws Exception {
		logger.info(" Entered Persona generation at time: " + System.currentTimeMillis());
		VariableManager.setVariableValue(contextKey, "process", "NEW");
		Properties props = residentRequestDto.getRequests().get(PersonaRequestType.PR_ResidentAttribute);
		Gender enumGender = Gender.Any;
		ResidentDataProvider provider = new ResidentDataProvider();
		if (props.containsKey("Gender")) {
			enumGender = Gender.valueOf(props.get("Gender").toString());
		}
		if (props.containsKey("Age")) {
			provider.addCondition(ResidentAttribute.RA_Age, ResidentAttribute.valueOf(props.get("Age").toString()));
		} else
			provider.addCondition(ResidentAttribute.RA_Age, ResidentAttribute.RA_Adult);

		if (props.containsKey("SkipGaurdian")) {
			provider.addCondition(ResidentAttribute.RA_SKipGaurdian, props.get("SkipGaurdian"));
		}
		provider.addCondition(ResidentAttribute.RA_Gender, enumGender);
		String primaryLanguage = "eng";
		if (props.containsKey("PrimaryLanguage")) {
			primaryLanguage = props.get("PrimaryLanguage").toString();
			provider.addCondition(ResidentAttribute.RA_PRIMARAY_LANG, primaryLanguage);
		}
		if (props.containsKey("SecondaryLanguage")) {
			provider.addCondition(ResidentAttribute.RA_SECONDARY_LANG, props.get("SecondaryLanguage").toString());
		}
		if (props.containsKey("Finger")) {
			provider.addCondition(ResidentAttribute.RA_Finger, Boolean.parseBoolean(props.get("Finger").toString()));
		}
		if (props.containsKey("Iris")) {
			provider.addCondition(ResidentAttribute.RA_Iris, Boolean.parseBoolean(props.get("Iris").toString()));
		}
		if (props.containsKey("Face")) {
			provider.addCondition(ResidentAttribute.RA_Photo, Boolean.parseBoolean(props.get("Face").toString()));
		}
		if (props.containsKey("LargeFace")) {
			provider.addCondition(ResidentAttribute.RA_LargeFace,
					Boolean.parseBoolean(props.get("LargeFace").toString()));
		}
		if (props.containsKey("ObstructedFace")) {
			provider.addCondition(ResidentAttribute.RA_ObstructedFace,
					Boolean.parseBoolean(props.get("ObstructedFace").toString()));
		}
		if (props.containsKey("Document")) {
			provider.addCondition(ResidentAttribute.RA_Document,
					Boolean.parseBoolean(props.get("Document").toString()));
		}
		if (props.containsKey("DocumentCategory")) {
			provider.addCondition(ResidentAttribute.RA_DocumentCategory, props.get("DocumentCategory").toString());
		}
		if (props.containsKey("LowQualityDocument")) {
			provider.addCondition(ResidentAttribute.RA_LowQualityDocument,
					Boolean.parseBoolean(props.get("LowQualityDocument").toString()));
		}
		if (props.containsKey("Invalid")) {
			List<String> invalidList = Arrays.asList(props.get("invalid").toString().split(",", -1));
			provider.addCondition(ResidentAttribute.RA_InvalidList, invalidList);
		}
		if (props.containsKey("Miss")) {

			List<String> missedList = Arrays.asList(props.get("Miss").toString().split(",", -1));
			provider.addCondition(ResidentAttribute.RA_MissList, missedList);
			RestClient.logInfo(contextKey, "before Genrate: missthese:" + missedList.toString());
		}
		if (props.containsKey("ThirdLanguage")) {

			provider.addCondition(ResidentAttribute.RA_THIRD_LANG, props.get("ThirdLanguage").toString());
		}
		if (props.containsKey("SchemaVersion")) {

			provider.addCondition(ResidentAttribute.RA_SCHEMA_VERSION, props.get("SchemaVersion").toString());
		}
		RestClient.logInfo(contextKey, "before Genrate");
		List<ResidentModel> lst = provider.generate(contextKey);
		RestClient.logInfo(contextKey, "After Genrate");
		JSONArray outIds = new JSONArray();
		try {
			String tmpDir = Files.createTempDirectory(RESIDENTS_PREFIX).toFile().getAbsolutePath();

			String existingValue = VariableManager.getVariableValue(contextKey, RESIDENTS_PREFIX) != null
					? VariableManager.getVariableValue(contextKey, RESIDENTS_PREFIX).toString()
					: "";

			String updatedValue;
			if (!existingValue.isEmpty()) {
				updatedValue = existingValue + "," + tmpDir;
			} else {
				updatedValue = tmpDir;
			}

			VariableManager.setVariableValue(contextKey, RESIDENTS_PREFIX, updatedValue);

			for (ResidentModel r : lst) {
				Path tempPath = Path.of(tmpDir, r.getId() + ".json");
				r.setPath(tempPath.toString());
				String jsonStr = r.toJSONString();
				CommonUtil.write(tempPath, jsonStr.getBytes());
				JSONObject id = new JSONObject();
				id.put("id", r.getId());
				id.put("path", tempPath.toFile().getAbsolutePath());
				outIds.put(id);
			}
		} catch (IOException e) {
			logger.error(e.getMessage());
			return "{\"" + e.getMessage() + "\"}";
		}

		JSONObject response = new JSONObject();
		response.put(STATUS, SUCCESS);
		response.put(RESPONSE, outIds);
		logger.info("Persona generated at time: " + System.currentTimeMillis());
		return response.toString();
	}

	public String cloneResidentData(String personaFilePath, String contextKey) throws IOException {
		Path source = personaPathValidator.validatePersonaFile(personaFilePath, contextKey);
		Path target = personaPathValidator.buildCloneTargetPath(source, contextKey);
		Files.copy(source, target, StandardCopyOption.REPLACE_EXISTING);
		RestClient.logInfo(contextKey, "Cloned resident data from " + source + " to " + target);
		JSONObject cloned = new JSONObject();
		cloned.put("path", target.toString());
		JSONObject response = new JSONObject();
		response.put(STATUS, SUCCESS);
		response.put(RESPONSE, cloned);
		return response.toString();
	}

	public JSONObject makePacketAndSync(String preregId, String templateLocation, String personaPath, String contextKey,
			String additionalInfoReqId) throws Exception {

		return makePacketAndSync(preregId, templateLocation, personaPath, contextKey, additionalInfoReqId, true, true);
	}

	public JSONObject makePacketAndSync(String preregId, String templateLocation, String personaPath, String contextKey,
			String additionalInfoReqId, boolean getRidFromSync, boolean genarateValidCbeff) throws Exception {
		if (RestClient.isDebugEnabled(contextKey))
			logger.info("makePacketAndSync for PRID : {}", preregId);
		logger.info("Entered makePacketAndSync at time: " + System.currentTimeMillis());
		apiRequestUtil.resetServerApiTrace(contextKey);
		Path idJsonPath = null;
		String process = null;
		String location = null;
		File targetDirectory = null;
		preregId = preregId.trim();
		boolean personaPathSet = false;
		try {
			if (!preregId.equals("0") && !preregId.equals("01")) {
				location = preregSyncService.downloadPreregPacket(preregId, contextKey);
				if (RestClient.isDebugEnabled(contextKey))
					logger.info("Downloaded the prereg packet in {} ", location);
				targetDirectory = Path.of(preregSyncService.getWorkDirectory(), preregId).toFile();
				if (!targetDirectory.exists() && !targetDirectory.mkdir())
					throw new Exception("Failed to create target directory ! PRID : " + preregId);

				if (!zipUtils.unzip(location, targetDirectory.getAbsolutePath(), contextKey))
					throw new Exception("Failed to unzip pre-reg packet >> " + preregId);

				idJsonPath = Path.of(targetDirectory.getAbsolutePath(), "ID.json");
				if (RestClient.isDebugEnabled(contextKey))
					logger.info("Unzipped the prereg packet {}, ID.json exists : {}", preregId,
							idJsonPath.toFile().exists());

			} else if (templateLocation != null) {

				idJsonPath = ContextUtils.idJsonPathFromTemplate(src, templateLocation);
			} else {
				idJsonPath = createIDJsonFromPersona(personaPath, contextKey);
			}
			if (templateLocation != null) {
				process = ContextUtils.ProcessFromTemplate(src, templateLocation);
			}
			if (personaPath != null && !personaPath.isBlank()) {
				Path safePersonaPath = personaPathValidator.validatePersonaFile(personaPath.trim(), contextKey);
				personaPath = safePersonaPath.toString();
				VariableManager.setVariableValue(contextKey, "packetSyncPersonaPath", personaPath);
				personaPathSet = true;
			}
			String packetPath = packetMakerService.createContainer(idJsonPath.toString(), templateLocation, src,
					process,
					preregId, contextKey, true, additionalInfoReqId, targetDirectory);

			if (personaPath != null && shouldPadPacketForLargeFace(personaPath)) {
				padPacketToDefaultMinSizeIfAvailable(packetPath);
			}

			try {
				byte[] packetBytes = CommonUtil.read(packetPath);
				VariableManager.setVariableValue(contextKey, "cachedPacketHash", cryptoUtil.getHexEncodedHash(packetBytes));
				VariableManager.setVariableValue(contextKey, "cachedPacketSize", String.valueOf(packetBytes.length));
			} catch (Exception e) {
				logger.warn("Could not pre-cache packet hash/size; will re-read during sync: {}", e.getMessage());
			}

			String response = null;
			if (RestClient.isDebugEnabled(contextKey))
				logger.info("Packet created : {}", packetPath);

			if (getRidFromSync) {
				logger.info("About to sync packet at time: " + System.currentTimeMillis());
				response = packetSyncService.syncPacketRid(packetPath, "dummy", "APPROVED", "dummy", process,
						contextKey,
						additionalInfoReqId);
				logger.info("packet sync done  at time: " + System.currentTimeMillis());
				if (RestClient.isDebugEnabled(contextKey))
					logger.info("RID Sync response : {}", response);
				JSONObject functionResponse = new JSONObject();
				JSONObject nobj = new JSONObject();

				JSONArray packets = new JSONArray(response);
				if (packets.length() > 0) {
					JSONObject resp = (JSONObject) packets.get(0);
					if (resp.getString(STATUS).equals(SUCCESS)) {

						String rid = resp.getString(REGISTRATIONID);
						logger.info("About to upload packet at time: " + System.currentTimeMillis());
						response = packetSyncService.uploadPacket(packetPath, contextKey);
						logger.info("Uploaded packet at time: " + System.currentTimeMillis());
						if (RestClient.isDebugEnabled(contextKey))
							logger.info("Packet Sync response : {}", response);
						JSONObject obj = new JSONObject(response);
						if (obj.getString(STATUS).equals("Packet has reached Packet Receiver")) {

							functionResponse.put(RESPONSE, nobj);
							nobj.put(STATUS, SUCCESS);
							nobj.put(REGISTRATIONID, rid);
							nobj.put("serverApiTrace", apiRequestUtil.consumeServerApiTrace(contextKey));
							return functionResponse;
						}
					}
				}
				functionResponse.put(RESPONSE, nobj);
				nobj.put(STATUS, "Failed");
				nobj.put("serverApiTrace", apiRequestUtil.consumeServerApiTrace(contextKey));

				return functionResponse;

			}

			JSONObject functionResponse = new JSONObject();
			JSONObject nobj = new JSONObject();
			try {
				response = packetSyncService.uploadPacket(packetPath, contextKey);
			} catch (Exception ex) {
				if (!isPacketNotFoundInSyncTable(ex)) {
					throw ex;
				}
				String processValue = process;
				if (processValue == null || processValue.isBlank()) {
					Object processVariable = VariableManager.getVariableValue(contextKey, "process");
					processValue = processVariable == null ? "" : processVariable.toString();
				}
				logger.warn(
						"Upload failed with Packet Not Found in Sync Table for packet {}. Syncing RID and retrying upload once.",
						packetPath);
				packetSyncService.syncPacketRid(packetPath, "dummy", "APPROVED", "dummy", processValue, contextKey,
						additionalInfoReqId);
				response = packetSyncService.uploadPacket(packetPath, contextKey);
			}
			if (RestClient.isDebugEnabled(contextKey))
				logger.info("Packet Upload response : {}", response);
			JSONObject obj = new JSONObject(response);
			if (obj.getString(STATUS).equals("Packet has reached Packet Receiver")) {
				functionResponse.put(RESPONSE, nobj);
				nobj.put(STATUS, SUCCESS);


				nobj.put(REGISTRATIONID, packetMakerService.getNewRegId());
				nobj.put("serverApiTrace", apiRequestUtil.consumeServerApiTrace(contextKey));
				logger.info("Packet sync and upload completed at time: " + System.currentTimeMillis());
				return functionResponse;
			}

			functionResponse.put(RESPONSE, nobj);
			nobj.put(STATUS, "Failed");
			nobj.put("serverApiTrace", apiRequestUtil.consumeServerApiTrace(contextKey));

			return functionResponse;
		} finally {
			if (personaPathSet) {
				VariableManager.removeVariableValue(contextKey, "packetSyncPersonaPath");
			}
			CommonUtil.cleanupPreregArtifacts(location, targetDirectory);
		}

	}

	private boolean isPacketNotFoundInSyncTable(Exception ex) {
		if (ex == null || ex.getMessage() == null) {
			return false;
		}
		return ex.getMessage().contains("RPR-PKR-001")
				|| ex.getMessage().contains("Packet Not Found in Sync Table");
	}

	private boolean shouldPadPacketForLargeFace(String personaPath) {
		try {
			Class<?> utilClass = Class.forName("io.mosip.testrig.dslrig.dataprovider.util.PacketSizeUtil");
			Object result = utilClass.getMethod("isLargeFaceRequested", String.class).invoke(null, personaPath);
			return result instanceof Boolean && (Boolean) result;
		} catch (ClassNotFoundException e) {
			logger.debug("PacketSizeUtil not available on classpath; skipping packet-size checks");
		} catch (Exception e) {
			logger.warn("Failed to evaluate large-face packet-size rule", e);
		}
		return false;
	}

	private void padPacketToDefaultMinSizeIfAvailable(String packetPath) {
		try {
			Class<?> utilClass = Class.forName("io.mosip.testrig.dslrig.dataprovider.util.PacketSizeUtil");
			int defaultMinBytes = utilClass.getField("DEFAULT_MIN_PACKET_BYTES").getInt(null);
			utilClass.getMethod("padFileToMinSize", String.class, int.class).invoke(null, packetPath, defaultMinBytes);
		} catch (ClassNotFoundException e) {
			logger.debug("PacketSizeUtil not available on classpath; skipping packet padding");
		} catch (Exception e) {
			logger.warn("Failed to pad packet to minimum size", e);
		}
	}

	public Path createIDJsonFromPersona(String personaFile, String contextKey) throws IOException {

		ResidentModel resident = loadPersona(personaFile, contextKey);
		JSONObject jsonIdentity = CreatePersona.createIdentity(resident, null, contextKey);
		JSONObject jsonWrapper = new JSONObject();
		jsonWrapper.put("identity", jsonIdentity);
		RestClient.logInfo(contextKey, jsonWrapper.toString());
		String tmpDir = Files.createTempDirectory("preregIds_").toFile().getAbsolutePath();

		String newPreregPath = tmpDir;
		String existingPreregValue = VariableManager.getVariableValue(contextKey, "preregIds_") != null
				? VariableManager.getVariableValue(contextKey, "preregIds_").toString()
				: "";

		String updatedPreregValue;
		if (!existingPreregValue.isEmpty()) {
			updatedPreregValue = existingPreregValue + "," + newPreregPath;
		} else {
			updatedPreregValue = newPreregPath;
		}

		VariableManager.setVariableValue(contextKey, "preregIds_", updatedPreregValue);

		Path tempPath = Path.of(tmpDir, resident.getId() + "_ID.json");
		CommonUtil.write(tempPath, jsonWrapper.toString().getBytes());

		return tempPath;

	}

	public String syncPacketRid(String containerFile, String name, String supervisorStatus, String supervisorComment,
			String proc, String contextKey, String additionalInfoReqId) throws Exception {

		RidSyncRequestData ridSyncRequestData = prepareRidSyncRequest(containerFile, name, supervisorStatus,
				supervisorComment, proc, contextKey, additionalInfoReqId);
		String ctxBaseUrl = contextProperty(contextKey, "mosip.test.baseurl", baseUrl);
		String ctxSyncApi = contextProperty(contextKey, "mosip.test.packet.syncapi", syncapi);
		JSONArray response = apiRequestUtil.syncRid(ctxBaseUrl, ctxBaseUrl + ctxSyncApi, ridSyncRequestData.getRequestBody(),
				APIRequestUtil.getUTCDateTime(ridSyncRequestData.getTimestamp()), contextKey);

		return response.toString();
	};

	public RidSyncReqResponseDTO syncPacketRidRequest(String containerFile, String name, String supervisorStatus,
			String supervisorComment, String proc, String contextKey, String additionalInfoReqId) throws Exception {

		RidSyncRequestData ridSyncRequestData = prepareRidSyncRequest(containerFile, name, supervisorStatus,
				supervisorComment, proc, contextKey, additionalInfoReqId);
		String centerId = null;
		String machineId = null;

		Properties props = contextUtils.loadServerContext(contextKey);
		for (Entry<Object, Object> entrySet : props.entrySet()) {
			if (entrySet.getKey().equals(MOSIP_TEST_REGCLIENT_CENTERID))
				centerId = entrySet.getValue().toString();
			else if (entrySet.getKey().equals(MOSIP_TEST_REGCLIENT_MACHINEID))
				machineId = entrySet.getValue().toString();
		}

		Map<String, String> headers = new HashMap<>();
		headers.put("timestamp", APIRequestUtil.getUTCDateTime(ridSyncRequestData.getTimestamp()));
		headers.put("Center-Machine-RefId", centerId + UNDERSCORE + machineId);

		return new RidSyncReqResponseDTO(headers, ridSyncRequestData.getRequestBody());

	}

	private String contextProperty(String contextKey, String key, String fallback) {
		if (contextKey == null || contextKey.isEmpty())
			return fallback;
		String value = contextUtils.loadServerContext(contextKey).getProperty(key);
		return value != null ? value : fallback;
	}

	private RidSyncRequestData prepareRidSyncRequest(String containerFile, String name, String supervisorStatus,
			String supervisorComment, String proc, String contextKey, String additionalInfoReqId)
			throws Exception, Exception {
		String centerId = VariableManager.getVariableValue(contextKey, "mosip.test.regclient.centerid").toString();
		String machineId = VariableManager.getVariableValue(contextKey, "machineid").toString();
		String langCode = contextProperty(contextKey, "mosip.test.primary.langcode", primaryLangCode);
		String version = contextProperty(contextKey, "mosip.version", mosipVersion);
		Path container = Path.of(containerFile);
		String rid = null;
		if (container.getName(container.getNameCount() - 1).toString().contains("-")) {
			rid = PacketMakerService.getRegIdFromPacketPath(containerFile);
		} else {
			rid = container.getName(container.getNameCount() - 1).toString().replace(".zip", "");
		}
		if (RestClient.isDebugEnabled(contextKey)) {
			logger.info("Syncing data for RID : {}", rid);
			logger.info("Syncing data: process:", proc);
		}
		JSONObject jsonObject = new JSONObject();
		jsonObject.put(REGISTRATIONID, rid);
		jsonObject.put("langCode", langCode);
		jsonObject.put("name", name);
		jsonObject.put("email", "");
		jsonObject.put("phone", "");
		jsonObject.put("registrationType", proc);

		Object checkSumObj = VariableManager.getVariableValue(contextKey, "invalidCheckSum");
		String checkSum = checkSumObj != null ? checkSumObj.toString() : "";
		Object cachedHash = VariableManager.getVariableValue(contextKey, "cachedPacketHash");
		Object cachedSize = VariableManager.getVariableValue(contextKey, "cachedPacketSize");
		if (cachedHash != null && cachedSize != null) {
			jsonObject.put("packetHashValue", checkSum.equalsIgnoreCase("invalidCheckSum") ? "INVALID_CHECKSUM" : cachedHash.toString());
			jsonObject.put("packetSize", Long.parseLong(cachedSize.toString()));
			VariableManager.removeVariableValue(contextKey, "cachedPacketHash");
			VariableManager.removeVariableValue(contextKey, "cachedPacketSize");
		} else {
			byte[] fileBytes = CommonUtil.read(containerFile);
			jsonObject.put("packetHashValue", checkSum.equalsIgnoreCase("invalidCheckSum") ? "INVALID_CHECKSUM" : cryptoUtil.getHexEncodedHash(fileBytes));
			jsonObject.put("packetSize", fileBytes.length);
		}
		jsonObject.put("supervisorStatus", supervisorStatus);
		jsonObject.put("supervisorComment", supervisorComment);

		if ("1.2".equals(version)) {
			String id = StringUtils.isNotBlank(additionalInfoReqId) ? additionalInfoReqId : rid;
			String packetId = (container.getName(container.getNameCount() - 1).toString()).replace(".zip", "");

			jsonObject.put("packetId", packetId);
			jsonObject.put("additionalInfoReqId", id);
		}

		JSONArray list = new JSONArray();
		list.put(jsonObject);

		JSONObject wrapper = new JSONObject();
		wrapper.put("id", "mosip.registration.sync");
		wrapper.put("requesttime", APIRequestUtil.getUTCDateTime(LocalDateTime.now(ZoneOffset.UTC)));
		wrapper.put("version", "1.0");
		wrapper.put("request", list);

		String packetCreatedDateTime = rid.substring(rid.length() - 14);
		String formattedDate = packetCreatedDateTime.substring(0, 8) + "T"
				+ packetCreatedDateTime.substring(packetCreatedDateTime.length() - 6);
		LocalDateTime timestamp = LocalDateTime.parse(formattedDate, DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss"));

		String requestBody = Base64.encodeBase64URLSafeString(cryptoUtil.encrypt(wrapper.toString().getBytes("UTF-8"),
				centerId + UNDERSCORE + machineId, timestamp, contextKey));
		return new RidSyncRequestData(requestBody, timestamp);
	}

	public String uploadPacket(String path, String contextKey) throws Exception {

		String ctxBaseUrl = contextProperty(contextKey, "mosip.test.baseurl", baseUrl);
		String ctxUploadApi = contextProperty(contextKey, "mosip.test.packet.uploadapi", uploadapi);


		VariableManager.setVariableValue(contextKey, "SUPERVISOR_APPROVAL_STATUS", "APPROVED");


		VariableManager.setVariableValue(contextKey, "META_INFO-CAPTURED_REGISTERED_DEVICES-Finger",
				"MOSIP-FINGER01-2345678901");
		VariableManager.setVariableValue(contextKey, "META_INFO-CAPTURED_REGISTERED_DEVICES-Face",
				"MOSIP-FACE01-2345678901");

		RestClient.logInfo(contextKey, ctxBaseUrl + ctxUploadApi + ",path=" + path);
		JSONObject response = apiRequestUtil.uploadFile(ctxBaseUrl, ctxBaseUrl + ctxUploadApi, path, contextKey);
		if (VariableManager.getVariableValue(contextKey, "mosip.test.temp") != null
				&& VariableManager.getVariableValue(contextKey, "mountPath") != null) {

			CommonUtil.deleteOldTempDir(VariableManager.getVariableValue(contextKey, "mountPath").toString()
					+ VariableManager.getVariableValue(contextKey, "mosip.test.temp").toString()
					+ contextKey.substring(0, contextKey.lastIndexOf("_context")), contextKey);
		}
		return response.toString();
	}

	public String preRegisterResident(List<String> personaFilePath, String contextKey) throws IOException {
		StringBuilder builder = new StringBuilder();


		for (String path : personaFilePath) {
			ResidentModel resident = loadPersona(path, contextKey);
			String response = PreRegistrationSteps.postApplication(resident, null, contextKey);

			saveRegIDMap(response, path);
			builder.append(response);
		}
		return builder.toString();
	}

	public String updateResidentApplication(String personaFilePath, String preregId, String contextKey)
			throws IOException {

		ResidentModel resident = loadPersona(personaFilePath, contextKey);
		return PreRegistrationSteps.putApplication(resident, preregId, contextKey);

	}

	public String preRegisterGetApplications(String status, String preregId, String contextKey) {
		return PreRegistrationSteps.getApplications(status, preregId, contextKey);
	}

	void saveRegIDMap(String preRegId, String personaFilePath) {
		Properties p = new Properties();
		try (FileReader reader = new FileReader(preRegMapFile); FileWriter writer = new FileWriter(preRegMapFile);) {

			p.load(reader);
			p.put(preRegId, personaFilePath);

			p.store(writer, "PreRegID to persona mapping file");

		} catch (IOException e) {
			logger.error("saveRegIDMap " + e.getMessage());
		}

	}

	String getPersona(String preRegId) {
		try (FileReader reader = new FileReader(preRegMapFile)) {
			Properties p = new Properties();
			p.load(reader);
			return p.getProperty(preRegId);
		} catch (IOException e) {
			logger.error(e.getMessage());
		}
		return null;
	}

	public String requestOtp(List<String> personaFilePath, String to, String contextKey) throws IOException {
		StringBuilder builder = new StringBuilder();
		for (String path : personaFilePath) {
			ResidentModel resident = loadPersona(path, contextKey);
			ResidentPreRegistration preReg = new ResidentPreRegistration(resident);
			builder.append(preReg.sendOtpTo(resident, to, contextKey));

		}
		return builder.toString();
	}

	public String verifyOtp(String personaFilePath, String to, String otp, String contextKey) throws IOException {
		ResidentModel resident = loadPersona(personaFilePath, contextKey);
		ResidentPreRegistration preReg = new ResidentPreRegistration(resident);

		if (otp != null && otp.isEmpty()) {
			preReg.fetchOtp(contextKey);
		}
		return preReg.verifyOtp(to, otp, contextKey);

	}

	public String getAvailableAppointments(String contextKey) {
		AppointmentModel res = PreRegistrationSteps.getAppointments(contextKey);
		return res.toJSONString();
	}

	public String bookSpecificAppointment(String preregId, AppointmentDto appointmentDto, String contextKey) {
		AppointmentTimeSlotModel ts = new AppointmentTimeSlotModel();
		ts.setFromTime(appointmentDto.getTime_slot_from());
		ts.setToTime(appointmentDto.getTime_slot_to());

		return PreRegistrationSteps.bookAppointment(preregId, appointmentDto.getAppointment_date(),
				appointmentDto.getRegistration_center_id(), ts, contextKey);

	}

	public String bookAppointment(String preRegID, int nthSlot, String contextKey) {

		String retVal = "{\"Failed\"}";
		Boolean bBooked = false;
		String base = VariableManager.getVariableValue(contextKey, "urlBase").toString().trim();
		String api = VariableManager.getVariableValue(VariableManager.NS_DEFAULT, "appointmentslots").toString().trim();

		AppointmentModel res = PreRegistrationSteps.getAppointments(contextKey);

		for (CenterDetailsModel a : res.getAvailableDates()) {
			if (!a.getHoliday()) {
				for (AppointmentTimeSlotModel ts : a.getTimeslots()) {
					if (ts.getAvailability() > 0) {
						nthSlot--;
						if (nthSlot == 0) {
							retVal = PreRegistrationSteps.bookAppointment(preRegID, a.getDate(), res.getRegCenterId(),
									ts, contextKey);
							bBooked = true;

							break;
						}
					}
				}
			}
			if (bBooked)
				break;
		}
		return retVal;
	}

	public static class SlotEntry {
		public final String date;
		public final String regCenterId;
		public final AppointmentTimeSlotModel slot;
		public final long createdTime; 

		public SlotEntry(String date, String regCenterId, AppointmentTimeSlotModel slot) {
			this.date = date;
			this.regCenterId = regCenterId;
			this.slot = slot;
			this.createdTime = System.currentTimeMillis(); 
		}

		public boolean isExpired() {
			return (System.currentTimeMillis() - createdTime) > SLOT_EXPIRATION_TIME_MS;
		}
	}

	public static void initializeSlots(String contextKey, boolean bHoliday) {
		AppointmentModel res = PreRegistrationSteps.getAppointments(contextKey);
		for (CenterDetailsModel center : res.getAvailableDates()) {
			if ((bHoliday && center.getHoliday()) || (!bHoliday && !center.getHoliday())) {
				for (AppointmentTimeSlotModel ts : center.getTimeslots()) {
					slotQueue.add(new SlotEntry(center.getDate(), res.getRegCenterId(), ts));
				}
			}
		}
	}

	private void cleanExpiredSlots() {
		slotQueue.removeIf(SlotEntry::isExpired);
	}

	public static void clearSlotQueue() {
		slotQueue.clear();
	}

	public String bookAppointmentSlot(String preRegID, int nthSlot, boolean bHoliday, String contextKey) {
		cleanExpiredSlots();
		if (slotQueue.isEmpty()) {
			initializeSlots(contextKey, bHoliday);
		}

		SlotEntry entry = null;
		for (int i = 0; i < nthSlot; i++) {
			entry = slotQueue.poll();
			if (entry == null) {
				return "{\"Failed: No available slots\"}";
			}
		}

		return PreRegistrationSteps.bookAppointment(
				preRegID,
				entry.date,
				entry.regCenterId,
				entry.slot,
				contextKey);
	}

	public void runBookingTask(String preRegID, String contextKey) {
		String result = bookAppointmentSlot(preRegID, 1, false, contextKey);
		logger.info(Thread.currentThread().getName() + ": " + result);
	}

	public String cancelAppointment(String preregId, AppointmentDto appointmentDto, String contextKey) {
		return PreRegistrationSteps.cancelAppointment(preregId, appointmentDto.getTime_slot_from(),
				appointmentDto.getTime_slot_to(), appointmentDto.getAppointment_date(),
				appointmentDto.getRegistration_center_id(), contextKey);

	}

	public String deleteApplication(String preregId, String contextKey) {
		return PreRegistrationSteps.deleteApplication(preregId, contextKey);
	}

	public String discardBooking(HashMap<String, String> map, String contextKey) {

		return PreRegistrationSteps.discardBooking(map, contextKey);
	}

	public String uploadDocuments(String personaFilePath, String preregId, String contextKey) throws IOException {

		StringBuilder responseBuilder = new StringBuilder();
		ResidentModel resident = loadPersona(personaFilePath, contextKey);

		PacketTemplateProvider provider = new PacketTemplateProvider();
		List<MosipIDSchema> documentSchemas = provider.getSchema(contextKey).getSchema();

		Path tempDir = Files.createTempDirectory("docs_");

		try {
			for (MosipIDSchema schema : documentSchemas) {

				if (!"documentType".equalsIgnoreCase(schema.getType())) {
					continue;
				}

				for (MosipDocument doc : resident.getDocuments()) {

					if (!schema.getSubType().equals(doc.getDocCategoryCode())) {
						continue;
					}

					int selectedDocIndex = 0;
					if (resident.getDocIndexes() != null && resident.getDocIndexes().containsKey(doc.getDocCategoryCode())) {
						selectedDocIndex = resident.getDocIndexes().get(doc.getDocCategoryCode());
					}
					if (selectedDocIndex < 0 || selectedDocIndex >= doc.getDocs().size()
							|| selectedDocIndex >= doc.getType().size()) {
						selectedDocIndex = 0;
					}

					String originalDocPath = doc.getDocs().get(selectedDocIndex);
					logger.info(
							"UploadDocuments selection -> preregId: {}, schemaId: {}, docCategory: {}, selectedIndex: {}, docType: {}, sourcePath: {}",
							preregId,
							schema.getId(),
							doc.getDocCategoryCode(),
							selectedDocIndex,
							doc.getType().get(selectedDocIndex).getDocTypeCode(),
							originalDocPath);
					String copiedFileName = schema.getId() + ".pdf";

					Path copiedDocPath = tempDir.resolve(copiedFileName).normalize();

					CommonUtil.copyFileWithBuffer(Paths.get(originalDocPath), copiedDocPath);

					JSONObject respObject = PreRegistrationSteps.UploadDocument(
							doc.getDocCategoryCode(),
							doc.getType().get(selectedDocIndex).getDocTypeCode(),
							doc.getDocCategoryLang(),
							copiedDocPath.toString(),
							preregId,
							contextKey);

					if (respObject != null) {
						responseBuilder.append(respObject.toString());
					}
				}
			}
		} finally {
			CommonUtil.deleteOldTempDir(tempDir.toString());
		}

		return responseBuilder.toString();
	}

	public String createPacketTemplates(List<String> personaFilePaths, String process, String outDir, String preregId,
			String contextKey, String purpose, String qualityScore, boolean genarateValidCbeff) throws IOException {
		logger.info("Template generation started at time: " + System.currentTimeMillis());
		if (process != null) {
			VariableManager.setVariableValue(contextKey, "process", process);
		}
		if (PacketTemplateCache.isEnabled(contextKey)) {
			try {
				String cacheKey = PacketTemplateCache.buildKey(contextKey, process, qualityScore, genarateValidCbeff,
						personaFilePaths, personaPathValidator);
				String cached = PacketTemplateCache.get(cacheKey);
				if (cached != null) {
					logger.info("Template cache hit for context {}", contextKey);
					return cached;
				}
			} catch (IOException e) {
				logger.warn("Template cache lookup skipped: {}", e.getMessage());
			}
		}
		String centerId = VariableManager.getVariableValue(contextKey, "mosip.test.regclient.centerid").toString();
		String machineId = VariableManager.getVariableValue(contextKey, "machineid").toString();
		boolean packetDirCreated = false;
		Path packetDir = null;
		JSONArray packetPaths = new JSONArray();

		RestClient.logInfo(contextKey, "createPacketTemplates->outDir:" + outDir);
		if (outDir == null || outDir.trim().equals("")) {
			packetDir = Files.createTempDirectory("packets_");
			String newPacketPath = packetDir.toFile().getAbsolutePath();
			String existingPacketValue = VariableManager.getVariableValue(contextKey, "packets_") != null
					? VariableManager.getVariableValue(contextKey, "packets_").toString()
					: "";

			String updatedPacketValue;
			if (!existingPacketValue.isEmpty()) {
				updatedPacketValue = existingPacketValue + "," + newPacketPath;
			} else {
				updatedPacketValue = newPacketPath;
			}

			VariableManager.setVariableValue(contextKey, "packets_", updatedPacketValue);
			RestClient.logInfo(contextKey, "packetDir=" + packetDir);
		} else {
			packetDir = Paths.get(outDir);
			RestClient.logInfo(contextKey, "packetDir=" + packetDir);
		}
		if (!packetDir.toFile().exists()) {
			packetDirCreated = packetDir.toFile().createNewFile();
			if (packetDirCreated)
				RestClient.logInfo(contextKey, "packetDirCreated:" + packetDirCreated);
		}
		PacketTemplateProvider packetTemplateProvider = new PacketTemplateProvider();

		try {
			JSONObject preregResponse = new JSONObject();
			JSONObject queryparam = new JSONObject();
			Properties props = contextUtils.loadServerContext(contextKey);
			if (props.containsKey("mosip.test.regclient.officerBiometricFileName")) {
				queryparam.put("type", "bio");
				String uin = props.getProperty("validUIN");
				String urlBase = props.getProperty("urlBase");
				preregResponse = apiRequestUtil.getJsonObject(urlBase, urlBase + idvid + uin, queryparam,
						new JSONObject(), contextKey);
			}
			for (String path : personaFilePaths) {
				ResidentModel resident = loadPersona(path, contextKey);
				PersonaBiometricsAssembler.ensureAssembled(resident,
						PersonaBiometricsAssembler.hintsFromResident(resident), contextKey);
				String packetPath = packetDir.toString() + File.separator + resident.getId();
				RestClient.logInfo(contextKey, "packetPath=" + packetPath);
				String returnMsg;
				MDS_SEMAPHORE.acquire();
				try {
					returnMsg = packetTemplateProvider.generate("registration_client", process, resident, packetPath,
							preregId,
							machineId, centerId, contextKey, props, preregResponse, purpose, qualityScore,
							genarateValidCbeff);
				} finally {
					MDS_SEMAPHORE.release();
				}
				if (returnMsg == null || !returnMsg.equalsIgnoreCase("Success"))
					return "{\"" + (returnMsg == null ? "template generation returned null" : returnMsg) + "\"}";

				JSONObject obj = new JSONObject();
				obj.put("id", resident.getId());
				obj.put("path", packetPath);
				RestClient.logInfo(contextKey, "createPacket:" + packetPath);
				RestClient.logInfo(contextKey, "obj=" + obj);
				packetPaths.put(obj);

			}
		} catch (Exception e) {
			logger.error("createPacketTemplates", e);
			return "{\"template generation failed\"}";
		}

		JSONObject response = new JSONObject();
		response.put("packets", packetPaths);
		logger.info("Template generated at time: " + System.currentTimeMillis());
		String responseJson = response.toString();
		if (PacketTemplateCache.isEnabled(contextKey)) {
			try {
				String cacheKey = PacketTemplateCache.buildKey(contextKey, process, qualityScore, genarateValidCbeff,
						personaFilePaths, personaPathValidator);
				PacketTemplateCache.put(cacheKey, responseJson);
			} catch (IOException e) {
				logger.warn("Template cache store skipped: {}", e.getMessage());
			}
		}
		return responseJson;

	}

	public String createPacketUpload(List<String> personaFilePaths, String source, String process, String uin,
			String regId,
			boolean validateToken, String contextKey) throws IOException {
		String machineId;
		String centerId;
		logger.info("Template generation started at time: " + System.currentTimeMillis());
		VariableManager.setVariableValue(contextKey, "process", process).toString();
		VariableManager.setVariableValue(contextKey, "source", source).toString();
		Path safePersonaPath = personaPathValidator.validatePersonaFile(personaFilePaths.get(0), contextKey);
		VariableManager.setVariableValue(contextKey, "personaFilePath", safePersonaPath.toString());
		String url = contextProperty(contextKey, "mosip.test.baseurl", baseUrl)
				+ "commons/v1/packetmanager/createPacket";
		JSONObject response;
		PacketTemplateProvider packetTemplateProvider = new PacketTemplateProvider();
		JSONObject requestNode = new JSONObject();
		try {
			Properties props = contextUtils.loadServerContext(contextKey);
			ResidentModel resident = ResidentModel.readPersona(safePersonaPath.toString());
			machineId = VariableManager.getVariableValue(contextKey, MOSIP_TEST_REGCLIENT_MACHINEID).toString();

			centerId = VariableManager.getVariableValue(contextKey, MOSIP_TEST_REGCLIENT_CENTERID).toString();
			VariableManager.setVariableValue(contextKey, "machineid", machineId);
			regId = packetMakerService.generateRegId(contextKey);
			logger.info("Generated CRVS RID (same as local packet): {}", regId);

			JSONObject returnMsg = packetTemplateProvider.generateCRVSField(source, resident, process, machineId,
					centerId, contextKey, props, regId, validateToken, uin);
			logger.info(returnMsg.toString());
			requestNode.put("id", regId);
			requestNode.put("version", "String");
			requestNode.put("requesttime", CommonUtil.getUTCDateTime(null));
			requestNode.put("request", returnMsg);
			logger.info(requestNode.toString());

			response = RestClient.put(url, requestNode, "crvs", contextKey);

		} catch (Exception e) {
			logger.error("createPacketTemplates", e);
			return "{\"" + e.getMessage() + "\"}";
		}
		return response.toString();
	}

	public String preRegToRegister(String templatePath, String preRegId, String personaPath, String contextKey,
			String additionalInfoReqId, boolean getRidFromSync, boolean genarateValidCbeff) throws Exception {

		return makePacketAndSync(preRegId, templatePath, personaPath, contextKey, additionalInfoReqId, getRidFromSync,
				genarateValidCbeff).toString();

	}

	public JSONObject updatePersona(Properties updateAttrs, ResidentModel persona, String contextKey) {
		JSONObject responseJson = new JSONObject();
		JSONObject oldValues = new JSONObject();
		JSONObject newValues = new JSONObject();

		synchronized (persona) {
			Iterator<Object> it = updateAttrs.keys().asIterator();
			BiometricDataModel bioData = null;

			while (it.hasNext()) {
				String key = it.next().toString();
				String value = updateAttrs.getProperty(key);
				key = key.toLowerCase().trim();


				MosipDocument doc = null;
				if (persona.getDocuments() != null) {
					for (MosipDocument md : persona.getDocuments()) {
						String docCategoryCode = md.getDocCategoryCode() == null ? "" : md.getDocCategoryCode().toLowerCase();
						String docCategoryName = md.getDocCategoryName() == null ? "" : md.getDocCategoryName().toLowerCase();
						if (docCategoryCode.equals(key) || docCategoryName.equals(key)) {
							doc = md;
							break;
						}
					}
				}

				if (doc != null) {
					JSONObject jsonDoc = new JSONObject(value);
					String typeName = jsonDoc.has("typeName") ? jsonDoc.get("typeName").toString() : "";
					String typeCode = jsonDoc.has("typeCode") ? jsonDoc.get("typeCode").toString() : "";
					int indx = -1;
					for (MosipDocTypeModel tm : doc.getType()) {
						indx++;
						if ((tm.getDocTypeCode() != null && tm.getDocTypeCode().equals(typeCode))
								|| (tm.getDocTypeName() != null && tm.getDocTypeName().equals(typeName)))
							break;
					}
					if (indx >= 0 && indx < doc.getType().size()) {
						String docFilePath = jsonDoc.has("docPath")
								? System.getProperty("java.io.tmpdir")
										+ VariableManager.getVariableValue(contextKey,
												"mosip.test.persona.largedocumentpath")
										+ "largeDocument.pdf"
								: null;
						if (docFilePath != null) {
							oldValues.put(key, doc.getDocs().get(indx));
							doc.getDocs().set(indx, docFilePath);
							newValues.put(key, docFilePath);
						}
					}
					continue;
				}

				switch (key) {
					case "gender":
						oldValues.put("gender", persona.getGender().toString());
						persona.setGender(Gender.valueOf(value));
						newValues.put("gender", value);
						break;

					case "email":
					case "emailid":
						oldValues.put("email", persona.getContact().getEmailId());
						persona.getContact().setEmailId(value);
						newValues.put("email", value);
						break;

					case "phone":
					case "phonenumber":
					case "mobilenumber":
						String oldPhone = persona.getContact() == null ? "" : persona.getContact().getMobileNumber();
						oldValues.put("phone", oldPhone == null ? "" : oldPhone);
						if (persona.getContact() != null) {
							persona.getContact().setMobileNumber(value == null ? "" : value);
						}
						newValues.put("phone", value == null ? "" : value);
						break;

					case "dob":
					case "dateofbirth":
						oldValues.put("dob", persona.getDob());
						if (value == null || value.trim().isEmpty()) {
							break;
						}
						if ("infant".equalsIgnoreCase(value)) {
							persona.setInfant(true);
							persona.setMinor(false);
							int randomAgeMonths = 1 + (int) (Math.random() * 48);
							value = LocalDate.now().minusMonths(randomAgeMonths)
									.format(DateTimeFormatter.ofPattern("yyyy/MM/dd"));
						} else if ("minor".equalsIgnoreCase(value)) {
							persona.setInfant(false);
							persona.setMinor(true);
							int randomAge = 5 + (int) (Math.random() * (18 - 5 + 1));
							value = LocalDate.now().minusYears(randomAge)
									.format(DateTimeFormatter.ofPattern("yyyy/MM/dd"));
						} else if ("adult".equalsIgnoreCase(value)) {
							persona.setInfant(false);
							persona.setMinor(false);
							persona.setGuardian(null);
							int randomAge = 18 + (int) (Math.random() * (80 - 18 + 1));
							value = LocalDate.now().minusYears(randomAge)
									.format(DateTimeFormatter.ofPattern("yyyy/MM/dd"));
						}
						persona.setDob(value);
						newValues.put("dob", value);
						break;

					case "bloodgroup":
					case "bg":
						DynamicFieldValueModel bg = persona.getBloodgroup();
						oldValues.put("bloodgroup", bg.getCode());
						bg.setCode(value);
						newValues.put("bloodgroup", value);
						break;

					case "maritalstatus":
					case "ms":
						DynamicFieldValueModel ms = persona.getMaritalStatus();
						oldValues.put("maritalstatus", ms.getCode());
						ms.setCode(value);
						newValues.put("maritalstatus", value);
						break;

					case "name":
						int count = 1;
						String primarylang = persona.getPrimaryLanguage();
						String secLang = persona.getSecondaryLanguage();
						List<Name> eng_names = null;
						List<Name> names_primary;
						List<Name> names_sec;

						if (primarylang != null && primarylang.startsWith(DataProviderConstants.LANG_CODE_ENGLISH)) {
							oldValues.put("name", persona.getName().getFirstName() + " "
									+ persona.getName().getMidName() + " " + persona.getName().getSurName());

							if (value == null || value.trim().isEmpty()) {

								names_primary = NameProvider.generateNames(persona.getGender(), primarylang, count,
										eng_names, contextKey);
								persona.setName(names_primary.get(0));
							} else {

								Name newName = new Name();
								newName.setFirstName(value);
								persona.setName(newName);
							}

							newValues.put("name", persona.getName().getFirstName() + " "
									+ persona.getName().getMidName() + " " + persona.getName().getSurName());
						}

						if (secLang != null && !secLang.startsWith(DataProviderConstants.LANG_CODE_ENGLISH)) {
							oldValues.put("name_seclang",
									persona.getName_seclang() != null ? persona.getName_seclang().getFirstName()
											: null);

							if (value == null || value.trim().isEmpty()) {

								names_sec = NameProvider.generateNames(persona.getGender(), secLang, count, eng_names,
										contextKey);
								persona.setName_seclang(names_sec.get(0));
							} else {

								Name newNameSec = new Name();
								newNameSec.setFirstName(value);
								persona.setName_seclang(newNameSec);
							}

							newValues.put("name_seclang", persona.getName_seclang().getFirstName());
						}
						break;

					case "lastname":
					case "surname":
						updateLastNameAttribute(persona, value, contextKey, oldValues, newValues);
						break;

					case "residencestatus":
					case "rs":
						if (value != null && !value.equals("")) {
							String lang = persona.getPrimaryLanguage();
							String[] parts = value.split("=");
							String rsCode = parts.length > 1 ? parts[1].trim() : parts[0].trim();
							lang = parts.length > 1 ? parts[0].trim() : lang;

							if (lang.equals(persona.getPrimaryLanguage())) {
								MosipIndividualTypeModel rs = persona.getResidentStatus();
								oldValues.put("residencestatus", rs.getCode());
								rs.setCode(rsCode);
								newValues.put("residencestatus", rsCode);
							} else {
								MosipIndividualTypeModel rs = persona.getResidentStatus_seclang();
								oldValues.put("residencestatus_seclang", rs.getCode());
								rs.setCode(rsCode);
								newValues.put("residencestatus_seclang", rsCode);
							}
						}
						break;

					default:
						oldValues.put(key, persona.getAddtionalAttributes().get(key));
						persona.getAddtionalAttributes().put(key, value);
						newValues.put(key, value);
						break;
				}
			}
		}

		responseJson.put("oldValues", oldValues);
		responseJson.put("newValues", newValues);
		return responseJson;
	}

	private void updateLastNameAttribute(ResidentModel persona, String value, String contextKey,
			JSONObject oldValues, JSONObject newValues) {
		if (persona.getName() == null) {
			persona.setName(new Name());
		}
		Name primaryName = persona.getName();
		String oldLastName = primaryName.getSurName();
		oldValues.put("lastName", oldLastName);

		String newLastName;
		if (value == null || value.trim().isEmpty()) {
			String lang = persona.getPrimaryLanguage() != null ? persona.getPrimaryLanguage()
					: DataProviderConstants.LANG_CODE_ENGLISH;
			newLastName = generateDistinctSurName(persona.getGender(), lang, oldLastName, contextKey);
		} else {
			newLastName = value.trim();
		}
		primaryName.setSurName(newLastName);
		newValues.put("lastName", newLastName);

		if (persona.getName_seclang() != null) {
			String oldSecLastName = persona.getName_seclang().getSurName();
			oldValues.put("lastName_seclang", oldSecLastName);
			String newSecLastName;
			if (value == null || value.trim().isEmpty()) {
				String secLang = persona.getSecondaryLanguage() != null ? persona.getSecondaryLanguage()
						: DataProviderConstants.LANG_CODE_ENGLISH;
				newSecLastName = generateDistinctSurName(persona.getGender(), secLang, oldSecLastName, contextKey);
			} else {
				newSecLastName = newLastName;
			}
			persona.getName_seclang().setSurName(newSecLastName);
			newValues.put("lastName_seclang", newSecLastName);
		}
	}

	private String generateDistinctSurName(Gender gender, String lang, String oldSurName, String contextKey) {
		Gender nameGender = gender != null ? gender : Gender.Male;
		String language = lang != null ? lang : DataProviderConstants.LANG_CODE_ENGLISH;
		for (int attempt = 0; attempt < 5; attempt++) {
			try {
				List<Name> generatedNames = NameProvider.generateNames(nameGender, language, 1, null, contextKey);
				if (generatedNames != null && !generatedNames.isEmpty()) {
					String generated = generatedNames.get(0).getSurName();
					if (generated != null && !generated.isBlank() && !generated.equals(oldSurName)) {
						return generated;
					}
				}
			} catch (Exception e) {
				logger.warn("Unable to generate a distinct last name on attempt {}: {}", attempt + 1, e.getMessage());
			}
		}
		return "Ln" + System.currentTimeMillis();
	}

	/**
	 * Lazy persona generation leaves {@code biometric} unset on disk until a packet
	 * template is built. Hash and mock-ABIS reads happen before that write, so
	 * assemble and persist capture here.
	 */
	private ResidentModel loadPersonaForBiometrics(String personaPath, String contextKey) throws Exception {
		ResidentModel persona = loadPersona(personaPath, contextKey);
		boolean dirty = false;
		if (PersonaBiometricsAssembler.needsAssembly(persona)) {
			PersonaBiometricsAssembler.ensureAssembled(persona,
					PersonaBiometricsAssembler.hintsFromResident(persona), contextKey);
			dirty = true;
		}
		if (persona.getBiometric() != null && persona.getBiometric().getCapture() == null) {
			MDSRCaptureModel capture = BiometricDataProvider.regenBiometricViaMDS(persona, contextKey, "Registration",
					"60", "NEW");
			if (capture != null && capture.getLstBiometrics() != null) {
				persona.getBiometric().setCapture(capture.getLstBiometrics());
				dirty = true;
			}
		}
		if (dirty) {
			persistPersona(persona, personaPath, contextKey);
		}
		return persona;
	}

	public String getPersonaData(List<UpdatePersonaDto> getPersonaRequest, String contextKey) throws Exception {

		Properties retProp = new Properties();

		for (UpdatePersonaDto req : getPersonaRequest) {

			ResidentModel persona = loadPersonaForBiometrics(req.getPersonaFilePath(), contextKey);
			List<String> retrieveAttrs = req.getRetriveAttributeList();
			if (retrieveAttrs != null) {
				for (String attr : retrieveAttrs) {
					Object val = null;
					String key = attr.trim();
					switch (key.toLowerCase()) {
						case "demodata":
							val = persona.loadDemoData();
							putNullableProperty(retProp, key, val);
							break;
						case "faceraw":
							val = persona.getBiometric().getRawFaceData();
							putNullableProperty(retProp, key, val);
							break;

						case "face":
							val = persona.getBiometric().getEncodedPhoto();
							putNullableProperty(retProp, key, val);
							break;
						case "face_encrypted":
							if (persona.getBiometric().getCapture() != null) {
								val = persona.getBiometric().getCapture()
										.get(DataProviderConstants.MDS_DEVICE_TYPE_FACE)
										.get(0).getBioValue();
							}
							putNullableProperty(retProp, key, val);
							break;
						case "iris":
							IrisDataModel irisval = persona.getBiometric().getIris();

							putNullableProperty(retProp, key, irisval == null ? null : irisval.toJSONString());
							break;
						case "iris_encrypted":
							IrisDataModel irisvalue = null;
							if (persona.getBiometric().getCapture() != null) {
								irisvalue = new IrisDataModel();

								List<MDSDeviceCaptureModel> lstIrisData = persona.getBiometric().getCapture()
										.get(DataProviderConstants.MDS_DEVICE_TYPE_IRIS);
								for (MDSDeviceCaptureModel cm : lstIrisData) {

									if (cm.getBioSubType().equals("Left"))
										irisvalue.setLeft(cm.getBioValue());
									else if (cm.getBioSubType().equals("Right"))
										irisvalue.setRight(cm.getBioValue());
								}
								val = irisvalue == null ? null : new JSONObject(irisvalue.toJSONString());
							}

							putNullableProperty(retProp, key, val);
							break;
						case "finger":
							String[] fps = persona.getBiometric().getFingerPrint();
							for (int i = 0; i < fps.length; i++) {
								retProp.put(DataProviderConstants.displayFingerName[i], fps[i]);
							}
							break;
						case "finger_encrypted":

							if (persona.getBiometric().getCapture() != null) {

								List<MDSDeviceCaptureModel> lstFingerData = persona.getBiometric().getCapture()
										.get(DataProviderConstants.MDS_DEVICE_TYPE_FINGER);
								for (MDSDeviceCaptureModel cm : lstFingerData) {
									retProp.put(cm.getBioSubType(), cm.getBioValue());
								}
							}
							break;
						case "fingerraw":
							byte[][] fpsraw = persona.getBiometric().getFingerRaw();
							for (int i = 0; i < fpsraw.length; i++) {
								retProp.put(DataProviderConstants.displayFingerName[i], fpsraw[i]);
							}
							break;
						case "finger_hash": {
							if (persona.getBiometric().getCapture() != null) {

								List<MDSDeviceCaptureModel> lstFingerData = persona.getBiometric().getCapture()
										.get(DataProviderConstants.MDS_DEVICE_TYPE_FINGER);
								for (MDSDeviceCaptureModel cm : lstFingerData) {
									byte[] valBytes = java.util.Base64.getUrlDecoder().decode(cm.getBioValue());
									retProp.put(cm.getBioSubType(), CommonUtil.getSHAFromBytes(valBytes));
								}
							}
						}
							break;
						case "iris_hash":
							IrisDataModel irisvalueh = null;
							if (persona.getBiometric().getCapture() != null) {
								irisvalueh = new IrisDataModel();

								List<MDSDeviceCaptureModel> lstIrisData = persona.getBiometric().getCapture()
										.get(DataProviderConstants.MDS_DEVICE_TYPE_IRIS);
								for (MDSDeviceCaptureModel cm : lstIrisData) {

									if (cm.getBioSubType().equals("Left")) {
										byte[] valBytes = java.util.Base64.getUrlDecoder().decode(cm.getBioValue());
										irisvalueh.setLeft(CommonUtil.getSHAFromBytes(valBytes));
									} else if (cm.getBioSubType().equals("Right")) {
										byte[] valBytes = java.util.Base64.getUrlDecoder().decode(cm.getBioValue());
										irisvalueh.setRight(CommonUtil.getSHAFromBytes(valBytes));
									}
								}
								val = irisvalueh;
							}

							putNullableProperty(retProp, key, val);
							break;
						case "face_hash":
							if (persona.getBiometric().getCapture() != null) {
								val = persona.getBiometric().getCapture()
										.get(DataProviderConstants.MDS_DEVICE_TYPE_FACE)
										.get(0).getBioValue();
								byte[] valBytes = java.util.Base64.getUrlDecoder().decode(val.toString());
								val = CommonUtil.getSHAFromBytes(valBytes);
							}
							putNullableProperty(retProp, key, val);
							break;
						case "address":
							JSONObject resp = new JSONObject();
							String secLang = persona.getSecondaryLanguage();
							String[] addr = persona.getAddress();

							if (secLang != null) {
								String[] addr_sec = persona.getAddress_seclang();
								for (int i = 0; i < 3; i++) {
									JSONArray addrJson = new JSONArray();
									JSONObject lineJson = new JSONObject();
									lineJson.put("language", persona.getPrimaryLanguage());
									lineJson.put("value", addr[i]);
									addrJson.put(lineJson);
									lineJson = new JSONObject();
									lineJson.put("language", persona.getSecondaryLanguage());
									lineJson.put("value", addr_sec[i]);
									addrJson.put(lineJson);
									resp.put("addressLine" + (i + 1), addrJson);
								}
							} else {
								for (int i = 0; i < 3; i++) {
									resp.put("addressLine" + (i + 1), addr[i]);
								}
							}
							retProp.put(key, resp);
							break;
					}

				}
			}

		}
		JSONObject jsonProps = new JSONObject(retProp);
		return jsonProps.toString();
	}

	private void putNullableProperty(Properties retProp, String key, Object value) {
		retProp.put(key, value == null ? JSONObject.NULL : value);
	}

	public String updatePersonaData(List<UpdatePersonaDto> updatePersonaRequest, String contextKey) throws Exception {
		JSONArray responseList = new JSONArray();

		for (UpdatePersonaDto req : updatePersonaRequest) {
			JSONObject individualResponse = new JSONObject();
			try {
				ResidentModel persona = loadPersona(req.getPersonaFilePath(), contextKey);
				List<String> regenAttrs = req.getRegenAttributeList();
				VariableManager.setVariableValue(contextKey, "regenAttribute",
						regenAttrs == null ? "" : String.join(",", regenAttrs));
				if (regenAttrs != null) {
					for (String attr : regenAttrs) {
						if (req.getTestPersonaPath() != null) {
							ResidentModel testPersona = loadPersona(req.getTestPersonaPath(), contextKey);
							ResidentDataProvider.updateBiometricWithTestPersona(persona, testPersona, attr, contextKey);
						} else {
							ResidentDataProvider.updateBiometric(persona, attr, contextKey);
						}
					}
					// updateBiometric clears capture; rebuild so mock-ABIS hash and packets use new bios
					if (persona.getBiometric() != null && !regenAttrs.isEmpty()) {
						try {
							MDSRCaptureModel capture = BiometricDataProvider.regenBiometricViaMDS(persona, contextKey,
									"Registration", "60", "UPDATE");
							if (capture != null && capture.getLstBiometrics() != null) {
								persona.getBiometric().setCapture(capture.getLstBiometrics());
							}
						} catch (Exception e) {
							logger.error("Failed to refresh MDS capture after biometric regen: {}", e.getMessage(), e);
						}
					}
				}

				Properties updateAttrs = req.getUpdateAttributeList();
				if (updateAttrs != null) {


					JSONObject updateResult = updatePersona(updateAttrs, persona, contextKey);
					individualResponse.put("file", req.getPersonaFilePath());
					individualResponse.put("updatedAttributes", updateResult);
				}

				List<String> missList = req.getMissAttributeList();
				if (missList != null && !missList.isEmpty())
					persona.setMissAttributes(missList);

				persistPersona(persona, req.getPersonaFilePath(), contextKey);
				individualResponse.put("status", "Success");

			} catch (IOException e) {
				individualResponse.put("status", "Failed");
				individualResponse.put("error", e.getMessage());
				logger.error("updatePersonaData:" + e.getMessage());
			}
			responseList.put(individualResponse);
		}

		JSONObject finalResponse = new JSONObject();
		finalResponse.put("result", responseList);
		return finalResponse.toString(2); 
	}

	public String updateResidentData(Hashtable<PersonaRequestType, Properties> hashtable, String uin, String rid,
			String contextKey)
			throws IOException {

		Properties list = hashtable.get(PersonaRequestType.PR_ResidentList);

		String filePathResident = null;
		String filePathParent = null;
		ResidentModel persona = null;
		ResidentModel guardian = null;

		for (Object key : list.keySet()) {
			String keyS = key.toString().toLowerCase();
			if (keyS.startsWith("uin")) {
				filePathResident = list.get(key).toString();
				persona = loadPersona(filePathResident, contextKey);
				persona.setUIN(uin);
			} else if (keyS.toString().startsWith("rid")) {
				filePathResident = list.get(key).toString();
				persona = loadPersona(filePathResident, contextKey);
				persona.setRID(rid);
			} else if (keyS.toString().startsWith("child")) {
				filePathResident = list.get(key).toString();
				persona = loadPersona(filePathResident, contextKey);
			} else if (keyS.startsWith("guardian")) {
				filePathParent = list.get(key).toString();
				guardian = loadPersona(filePathParent, contextKey);
			}
		}
		if (guardian != null && persona != null)
			persona.setGuardian(guardian);
		if (persona != null) {
			persistPersona(persona, filePathResident, contextKey);
			return "{\"response\":\"SUCCESS\"}";
		} else {
			return "{\"response\":\"FAIL\"}";
		}
	}

	public String updatePersonaBioExceptions(BioExceptionDto personaBERequestDto, String contextKey) {

		RestClient.logInfo(contextKey, "updatePersonaBioExceptions:" + contextKey);
		try {
			ResidentModel persona = loadPersona(personaBERequestDto.getPersonaFilePath(), contextKey);

			persona.setBioExceptions(personaBERequestDto.getExceptions());

			persistPersona(persona, personaBERequestDto.getPersonaFilePath(), contextKey);
		} catch (Exception e) {
			logger.error("updatePersonaBioExceptions:" + e.getMessage());
		}
		return null;
	}

	public String bulkuploadPackets(List<String> packetPaths, String contextKey) {
		return MosipDataSetup.uploadPackets(packetPaths, contextKey);

	}

	public String getPacketTags(String contextKey) {
		JSONObject packetTags = new JSONObject();

		packetTags.put("META_INFO-OPERATIONS_DATA-supervisorId",
				VariableManager.getVariableValue(contextKey, "META_INFO-OPERATIONS_DATA-supervisorId") == null
						? "--TAG_VALUE_NOT_AVAILABLE--"
						: VariableManager.getVariableValue(contextKey, "META_INFO-OPERATIONS_DATA-supervisorId")
								.toString());

		packetTags.put("Biometric_Quality-Iris",
				VariableManager.getVariableValue(contextKey, "Biometric_Quality-Iris") == null
						? "--Biometrics-Not-Available--"
						: VariableManager.getVariableValue(contextKey, "Biometric_Quality-Iris").toString());

		packetTags.put("INTRODUCER_AVAILABILITY",
				VariableManager.getVariableValue(contextKey, "INTRODUCER_AVAILABILITY").toString());

		packetTags.put("META_INFO-CAPTURED_REGISTERED_DEVICES-Finger",
				VariableManager.getVariableValue(contextKey, "META_INFO-CAPTURED_REGISTERED_DEVICES-Finger") == null
						? "--TAG_VALUE_NOT_AVAILABLE--"
						: VariableManager.getVariableValue(contextKey, "META_INFO-CAPTURED_REGISTERED_DEVICES-Finger")
								.toString());

		packetTags.put("META_INFO-META_DATA-centerId",
				VariableManager.getVariableValue(contextKey, "META_INFO-META_DATA-centerId") == null
						? "--TAG_VALUE_NOT_AVAILABLE--"
						: VariableManager.getVariableValue(contextKey, "META_INFO-META_DATA-centerId").toString());

		packetTags.put("Biometric_Quality-Face",
				VariableManager.getVariableValue(contextKey, "Biometric_Quality-Face") == null
						? "--TAG_VALUE_NOT_AVAILABLE--"
						: VariableManager.getVariableValue(contextKey, "Biometric_Quality-Face").toString());

		packetTags.put("Biometric_Quality-Finger",
				VariableManager.getVariableValue(contextKey, "Biometric_Quality-Finger") == null
						? "--TAG_VALUE_NOT_AVAILABLE--"
						: VariableManager.getVariableValue(contextKey, "Biometric_Quality-Finger").toString());

		packetTags.put("EXCEPTION_BIOMETRICS",
				VariableManager.getVariableValue(contextKey, "EXCEPTION_BIOMETRICS") == null
						? "--TAG_VALUE_NOT_AVAILABLE--"
						: VariableManager.getVariableValue(contextKey, "EXCEPTION_BIOMETRICS").toString());

		packetTags.put("ID_OBJECT-gender",
				VariableManager.getVariableValue(contextKey, "ID_OBJECT-gender") == null ? "--TAG_VALUE_NOT_AVAILABLE--"
						: VariableManager.getVariableValue(contextKey, "ID_OBJECT-gender").toString());

		packetTags.put("META_INFO-CAPTURED_REGISTERED_DEVICES-Face",
				VariableManager.getVariableValue(contextKey, "META_INFO-CAPTURED_REGISTERED_DEVICES-Face") == null
						? "--TAG_VALUE_NOT_AVAILABLE--"
						: VariableManager.getVariableValue(contextKey, "META_INFO-CAPTURED_REGISTERED_DEVICES-Face")
								.toString());

		packetTags.put("AGE_GROUP",
				VariableManager.getVariableValue(contextKey, "AGE_GROUP") == null ? "--TAG_VALUE_NOT_AVAILABLE--"
						: VariableManager.getVariableValue(contextKey, "AGE_GROUP").toString());

		packetTags.put("SUPERVISOR_APPROVAL_STATUS",
				VariableManager.getVariableValue(contextKey, "SUPERVISOR_APPROVAL_STATUS") == null
						? "--TAG_VALUE_NOT_AVAILABLE--"
						: VariableManager.getVariableValue(contextKey, "SUPERVISOR_APPROVAL_STATUS").toString());

		packetTags.put("META_INFO-OPERATIONS_DATA-officerId",
				VariableManager.getVariableValue(contextKey, "META_INFO-OPERATIONS_DATA-officerId") == null
						? "--TAG_VALUE_NOT_AVAILABLE--"
						: VariableManager.getVariableValue(contextKey, "META_INFO-OPERATIONS_DATA-officerId")
								.toString());

		packetTags.put("ID_OBJECT-residenceStatus",
				VariableManager.getVariableValue(contextKey, "ID_OBJECT-residenceStatus") == null
						? "--TAG_VALUE_NOT_AVAILABLE--"
						: VariableManager.getVariableValue(contextKey, "ID_OBJECT-residenceStatus").toString());

		return packetTags.toString();

	}

	public String validatePacket(String packetPath, String processArg, String contextKey) {

		JSONObject ret = new JSONObject();
		ret.put(STATUS, SUCCESS);
		String tempPacketRootFolder = Path.of(packetPath).toString();
		String jsonSchema = MosipMasterData.getIDSchemaSchemaLatestVersion(contextKey);
		String processRoot = Path
				.of(tempPacketRootFolder, src, VariableManager.getVariableValue(contextKey, "process").toString())
				.toString();
		String packetRoot = Path.of(processRoot, "rid_id").toString();
		String identityJson = CommonUtil.readFromJSONFile(packetRoot + "/ID.json");
		try {

			CommonUtil.validateJSONSchema(jsonSchema, identityJson);

		} catch (ValidationException ex) {

			ret.put(STATUS, "Error");
			ret.put("message", ex.getMessage());

		}
		return ret.toString();
	}

	public String setPersonaMockABISExpectation(List<MockABISExpectationsDto> expectations, String contextKey)
			throws Exception {

		String bdbString = "";
		String[] duplicateBdbs;
		for (MockABISExpectationsDto expct : expectations) {

			ResidentModel persona = loadPersonaForBiometrics(expct.getPersonaPath(), contextKey);
			if (persona.getBiometric() == null || persona.getBiometric().getCapture() == null) {
				throw new IOException("Persona biometric capture is missing for " + expct.getPersonaPath());
			}

			List<String> modalities = expct.getModalities();
			List<MDSDeviceCaptureModel> capFingers = persona.getBiometric().getCapture()
					.get(DataProviderConstants.MDS_DEVICE_TYPE_FINGER);
			List<MDSDeviceCaptureModel> capFace = persona.getBiometric().getCapture()
					.get(DataProviderConstants.MDS_DEVICE_TYPE_FACE);
			List<MDSDeviceCaptureModel> capIris = persona.getBiometric().getCapture()
					.get(DataProviderConstants.MDS_DEVICE_TYPE_IRIS);
			List<String> subTypeBdbStr = new ArrayList<String>();
			if (modalities != null) {
				for (String m : modalities) {
					if (m.toLowerCase().contains("finger") || m.toLowerCase().contains("right thumb")
							|| m.toLowerCase().contains("left thumb")) {
						for (int i = 0; i < capFingers.size(); i++) {
							MDSDeviceCaptureModel mds = capFingers.get(i);
							if (mds.getBioSubType().equals(m)) {
								bdbString = capFingers.get(i).getBioValue();
								subTypeBdbStr.add(bdbString);
								RestClient.logInfo(contextKey, MODALITY + m);
								break;
							}
						}
					} else if (m.toLowerCase().contains("iris") || m.toLowerCase().contains("left")
							|| m.toLowerCase().contains("right")) {
						for (int i = 0; i < capIris.size(); i++) {
							MDSDeviceCaptureModel mds = capIris.get(i);
							if (mds.getBioSubType().equals(m)) {
								bdbString = capIris.get(i).getBioValue();
								subTypeBdbStr.add(bdbString);
								RestClient.logInfo(contextKey, MODALITY + m);
								break;
							}
						}

					} else if (m.toLowerCase().contains("face")) {
						bdbString = capFace.get(0).getBioValue();
						subTypeBdbStr.add(bdbString);
						RestClient.logInfo(contextKey, MODALITY + m);
					}

				}

			} else {
				bdbString = capFingers.get(0).getBioValue();
				RestClient.logInfo(contextKey, "else part -->bdbString : " + bdbString);
				subTypeBdbStr.add(bdbString);
			}

			if (expct.isDuplicate()) {
				List<String> refHashs = expct.getRefHashs();
				if (refHashs != null && refHashs.size() > 0) {
					duplicateBdbs = new String[refHashs.size()];
					for (int i = 0; i < duplicateBdbs.length; i++)
						duplicateBdbs[i] = refHashs.get(i);
				} else {
					duplicateBdbs = new String[2];
					duplicateBdbs[0] = capFingers.get(1).getBioValue();
					duplicateBdbs[1] = capFingers.get(2).getBioValue();
				}
			} else
				duplicateBdbs = null;
			List<String> reponse = new ArrayList<>();
			for (String b : subTypeBdbStr) {
				String responseStr = MosipDataSetup.configureMockABISBiometric(b, expct.isDuplicate(), duplicateBdbs,
						(expct.getDelaySec() <= 0 ? DataProviderConstants.DEFAULT_ABIS_DELAY : expct.getDelaySec()),
						expct.getOperation(), contextKey, expct.getStatusCode(), expct.getFailureReason(),
						expct.isDeleteAfterUse());
				reponse.add(responseStr);
			}
			RestClient.logInfo(contextKey, String.join(", ", reponse));
		}

		return STATUS_SUCCESS;
	}

	public String updateMachine(MosipMachineModel machine, String contextKey) {
		MosipDataSetup.updateMachine(machine, contextKey);
		return STATUS_SUCCESS;
	}

	public String updatePreRegistrationStatus(String preregId, String statusCode, String contextKey) {
		return MosipDataSetup.updatePreRegStatus(preregId, statusCode, contextKey);

	}

	public String updatePreRegAppointment(String preregId, String contextKey) {
		return PreRegistrationSteps.updatePreRegAppointment(preregId, contextKey);	
	}

	public String deleteMockAbisExpectations(String contextKey, String mockId) {

		return MosipDataSetup.deleteMockAbisExpectations(contextKey, mockId);

	}

	public String reprocessPacket(String rid, String workflowInstanceId, String regType, String contextKey)
			throws Exception {
		String url = contextProperty(contextKey, "mosip.test.baseurl", baseUrl)
				+ "registrationprocessor/v1/securezone/notification";
		if (regType == null || regType.isBlank()) {
			throw new IllegalArgumentException("reg_type is required for securezone reprocess of rid=" + rid);
		}
		String resolvedRegType = regType.trim().toUpperCase();
		JSONObject requestBody = new JSONObject();
		requestBody.put("reg_type", resolvedRegType);
		requestBody.put("rid", rid);
		requestBody.put("isValid", true);
		requestBody.put("internalError", false);
		requestBody.put("messageBusAddress", JSONObject.NULL);
		requestBody.put("retryCount", JSONObject.NULL);
		requestBody.put("tags", JSONObject.NULL);
		requestBody.put("lastHopTimestamp", JSONObject.NULL);
		requestBody.put("source", JSONObject.NULL);
		requestBody.put("iteration", 1);
		requestBody.put("workflowInstanceId", workflowInstanceId);

		logger.info("Reprocess securezone notification for rid={}, reg_type={}, workflowInstanceId={}", rid,
				resolvedRegType, workflowInstanceId);

		JSONObject response = RestClient.post(url, requestBody, "regproc", contextKey);

		return response.toString();
	}

	public String syncAndUpload(String rid, String contextKey)
			throws Exception {
		String url = contextProperty(contextKey, "mosip.test.baseurl", baseUrl)
				+ "registrationprocessor/v1/workflowmanager/workflowinstance";
		ResidentModel resident = loadPersona(
				VariableManager.getVariableValue(contextKey, "personaFilePath").toString(), contextKey);

		JSONObject outerRequest = new JSONObject();
		outerRequest.put("id", "mosip.registration.processor.workflow.instance");
		outerRequest.put("requesttime", CommonUtil.getUTCDateTime(null));
		outerRequest.put("version", "v1");


		JSONObject innerRequest = new JSONObject();
		innerRequest.put(REGISTRATIONID, rid);
		innerRequest.put("process", VariableManager.getVariableValue(contextKey, "process").toString());
		innerRequest.put("source", VariableManager.getVariableValue(contextKey, "source").toString());
		innerRequest.put("additionalInfoReqId", ""); 


		JSONObject notificationInfo = new JSONObject();
		notificationInfo.put("name", (resident.getName().getFirstName() + " " + resident.getName().getMidName() + " "
				+ resident.getName().getSurName()));
		notificationInfo.put("phone", resident.getContact().getMobileNumber()); 
		notificationInfo.put("email", resident.getContact().getEmailId()); 

		innerRequest.put("notificationInfo", notificationInfo);
		outerRequest.put("request", innerRequest);


		JSONObject response = RestClient.post(url, outerRequest, "crvs", contextKey);

		return response.toString();
	}

}
