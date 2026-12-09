package io.mosip.testrig.dslrig.packetcreator.service;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;


import java.io.FileReader;
import java.io.IOException;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.io.InputStream;
import java.io.RandomAccessFile;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.regex.Pattern;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;
import java.util.UUID;

import org.json.JSONObject;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.codec.Base64;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

import io.restassured.http.ContentType;
import io.restassured.response.Response;
import static io.restassured.RestAssured.given;

import io.mosip.testrig.dslrig.dataprovider.util.CommonUtil;
import io.mosip.testrig.dslrig.dataprovider.util.RestClient;
import io.mosip.testrig.dslrig.dataprovider.util.ServiceException;
import io.mosip.testrig.dslrig.dataprovider.variables.VariableManager;

@Service
public class CommandsService {

	@Value("${mosip.test.testcase.propertypath:../deploy/testcases.properties}")
	private String propertyPath;

	@Value("${mosip.test.uploads:../deploy/uploads}")
	private String uploadPath;

	@Value("${mosip.test.baseurl}")
	private String baseUrl;

	@Value("${mosip.test.pinglistfile:../deploy/pinglist.txt}")
	private String pinglistfile;

	@Value("${mosip.test.idrepo.actuator.info.path:idrepository/v1/identity/actuator/info}")
	private String idRepoActuatorInfoPath;

	@Value("${mosip.test.packetmanager.caches.path:/commons/v1/packetmanager/actuator/caches}")
	private String packetManagerCachesPath;

	private static final String[] PACKET_MANAGER_CACHE_NAMES = { "packet", "packets", "tags" };
	private static final Pattern SAFE_MACHINE_ID = Pattern.compile("^[A-Za-z0-9._-]+$");
	private static final String PRIVATE_KEYS_DIR = "privatekeys";
	private static final String PACKETS_TEMP_KEY = "packets_";

	@Value("${mosip.test.persona.configpath}")
	private String personaConfigPath;

	@Autowired
	private ContextUtils contextUtils;

	private static final Logger logger = LoggerFactory.getLogger(CommandsService.class);

	public String checkContext(String contextKey, String module, String eSignetDeployed) throws IOException {

		Properties props = contextUtils.loadServerContext(contextKey);
		String ctxBaseUrl = props.getProperty("urlBase");
		String eSignetbaseurl = props.getProperty("eSignetbaseurl");


		File file = new File(pinglistfile);


		JSONObject retJson = new JSONObject();
		String line;
		try (FileReader fr = new FileReader(file); BufferedReader br = new BufferedReader(fr)) {

			List<String> failedAPIs = new ArrayList<String>();
			boolean allModules = false;
			if (module == null || module.equals("")) {
				allModules = true;
			}
			while ((line = br.readLine()) != null) {

				if (line.trim().equals("") || line.trim().startsWith("#"))
					continue;

				boolean bcheck = false;

				String controllerPath = line.trim();
				String modName = null;
				String[] parts = controllerPath.split("=");
				if (parts.length > 1) {


					if (parts[1].contains("esignet") && !eSignetDeployed.equalsIgnoreCase("true"))
						continue;

					controllerPath = parts[1];
					modName = parts[0].trim();
				}
				if (allModules)
					bcheck = true;
				else {
					if (modName == null || module.equalsIgnoreCase(modName))
						bcheck = true;
				}
				if (bcheck) {
					RestClient.logInfo(contextKey, controllerPath);
					Boolean bRet1;
					if (parts[1].contains("esignet") && !eSignetDeployed.equalsIgnoreCase("true"))
						bRet1 = RestClient.checkActuatorNoAuth(eSignetbaseurl+"/" + controllerPath.trim(), contextKey);
					else
						bRet1 = RestClient.checkActuatorNoAuth(ctxBaseUrl + controllerPath.trim(), contextKey);
					if (bRet1 == false) {
						failedAPIs.add(line);
					}
				}
			}
			fr.close();
			if (failedAPIs.isEmpty())
				retJson.put("status", true);
			else {
				retJson.put("status", false);
				retJson.put("failed", failedAPIs);
			}
		} catch (ServiceException se) {
            throw se;
        } catch (Exception ex) {
            logger.error("Command execution failed", ex);

            throw new ServiceException(
                    HttpStatus.INTERNAL_SERVER_ERROR,
                    "CHECK_CONTEXT_FAIL",
                    ctxBaseUrl,
                    ex,
                    ex.getMessage()
            );
        }

        return retJson.toString();
	}

	public String getIdRepoActuatorInfo(String contextKey, String targetBaseUrlOverride) {
		try {
			String envBaseUrl = resolveTargetBaseUrl(contextKey, targetBaseUrlOverride);
			String infoUrl = joinBaseUrlAndPath(envBaseUrl, idRepoActuatorInfoPath);
			RestClient.logInfo(contextKey, "Fetching id-repository actuator info from " + infoUrl);
			Response response = given().relaxedHTTPSValidation()
					.contentType(ContentType.JSON).accept(ContentType.JSON).get(infoUrl);
			if (response == null || response.getStatusCode() != 200) {
				int status = response == null ? -1 : response.getStatusCode();
				String body = response == null ? "" : response.getBody().asString();
				throw new ServiceException(HttpStatus.BAD_GATEWAY, "IDREPO_ACTUATOR_INFO_FAIL", infoUrl,
						"HTTP " + status + ": " + body);
			}
			String body = response.getBody().asString();
			JSONObject json = new JSONObject(body);
			if (!json.has("build") || !json.getJSONObject("build").has("version")) {
				throw new ServiceException(HttpStatus.BAD_GATEWAY, "IDREPO_ACTUATOR_INFO_INVALID", infoUrl, body);
			}
			return json.toString();
		} catch (ServiceException se) {
			throw se;
		} catch (Exception ex) {
			logger.error("getIdRepoActuatorInfo failed for context {}", contextKey, ex);
			throw new ServiceException(HttpStatus.BAD_GATEWAY, "IDREPO_ACTUATOR_INFO_FAIL", contextKey, ex,
					ex.getMessage());
		}
	}

	public String clearPacketManagerCaches(String contextKey) {
		String cachesUrl = joinBaseUrlAndPath(resolveTargetBaseUrl(contextKey, null), packetManagerCachesPath);
		try {
			RestClient.logInfo(contextKey, "Listing packet manager caches from " + cachesUrl);
			Response listed = RestClient.getWithoutCookie(cachesUrl, ContentType.JSON);
			if (listed == null || listed.getStatusCode() != 200) {
				throw cacheClearFailure(cachesUrl, listed);
			}
			String body = listed.getBody() == null ? "" : listed.getBody().asString();
			if (!hasCache(body, "packet") || !hasCache(body, "packets")) {
				throw new ServiceException(HttpStatus.BAD_GATEWAY, "PACKET_MANAGER_CACHE_CLEAR_FAIL", cachesUrl,
						"packet and packets caches were not listed: " + body);
			}
			boolean tagsListed = hasCache(body, "tags");
			JSONObject cleared = new JSONObject();
			for (String cacheName : PACKET_MANAGER_CACHE_NAMES) {
				if ("tags".equals(cacheName) && !tagsListed) {
					continue;
				}
				String cacheUrl = joinBaseUrlAndPath(cachesUrl, cacheName);
				RestClient.logInfo(contextKey, "Clearing packet manager cache " + cacheUrl);
				Response deleted = RestClient.deleteWithoutCookie(cacheUrl);
				int status = deleted == null ? -1 : deleted.getStatusCode();
				if (status != 204 && status != 200) {
					throw cacheClearFailure(cacheUrl, deleted);
				}
				cleared.put(cacheName, status);
			}
			return cleared.toString();
		} catch (ServiceException se) {
			throw se;
		} catch (Exception ex) {
			logger.error("clearPacketManagerCaches failed for context {}", contextKey, ex);
			throw new ServiceException(HttpStatus.BAD_GATEWAY, "PACKET_MANAGER_CACHE_CLEAR_FAIL", cachesUrl, ex,
					ex.getMessage());
		}
	}

	private static ServiceException cacheClearFailure(String url, Response response) {
		int status = response == null ? -1 : response.getStatusCode();
		String body = response == null || response.getBody() == null ? "" : response.getBody().asString();
		return new ServiceException(HttpStatus.BAD_GATEWAY, "PACKET_MANAGER_CACHE_CLEAR_FAIL", url,
				"HTTP " + status + ": " + body);
	}

	private static boolean hasCache(String body, String cacheName) {
		return java.util.regex.Pattern.compile("\"" + java.util.regex.Pattern.quote(cacheName) + "\"\\s*:")
				.matcher(body).find();
	}

	private String resolveTargetBaseUrl(String contextKey, String targetBaseUrlOverride) {
		if (targetBaseUrlOverride != null && !targetBaseUrlOverride.isBlank()) {
			return decodeTargetBaseUrl(targetBaseUrlOverride);
		}
		Properties props = contextUtils.loadServerContext(contextKey);
		String fromContext = props.getProperty("urlBase");
		if (fromContext != null && !fromContext.isBlank()) {
			return fromContext.trim();
		}
		if (baseUrl != null && !baseUrl.isBlank()) {
			return baseUrl.trim();
		}
		throw new ServiceException(HttpStatus.BAD_REQUEST, "TARGET_BASE_URL_MISSING",
				"targetBaseUrl query parameter, context urlBase, or mosip.test.baseurl must be configured");
	}

	private static String decodeTargetBaseUrl(String value) {
		String normalized = value.trim();
		for (int i = 0; i < 2 && normalized.contains("%"); i++) {
			try {
				String decoded = URLDecoder.decode(normalized, StandardCharsets.UTF_8);
				if (decoded.equals(normalized)) {
					break;
				}
				normalized = decoded;
			} catch (IllegalArgumentException ex) {
				break;
			}
		}
		return normalized;
	}

	private static String joinBaseUrlAndPath(String baseUrl, String apiPath) {
		if (baseUrl == null || baseUrl.isBlank()) {
			throw new ServiceException(HttpStatus.BAD_REQUEST, "TARGET_BASE_URL_MISSING",
					"targetBaseUrl query parameter, context urlBase, or mosip.test.baseurl must be configured");
		}
		String base = baseUrl.trim();
		String path = apiPath == null ? "" : apiPath.trim();
		if (base.endsWith("/") && path.startsWith("/")) {
			return base + path.substring(1);
		}
		if (!base.endsWith("/") && !path.startsWith("/")) {
			return base + "/" + path;
		}
		return base + path;
	}

	public String writeToFile(String contextKey, Properties requestData, long offset) throws IOException {
		if (requestData == null) {
			throw new ServiceException(HttpStatus.BAD_REQUEST, "WRITE_TO_FILE_FAIL", null, "request body is required");
		}
		String filePath = requestData.getProperty("filePath");
		String base64data = requestData.getProperty("base64data");
		if (base64data == null || base64data.isBlank()) {
			throw new ServiceException(HttpStatus.BAD_REQUEST, "WRITE_TO_FILE_FAIL", null, "base64data is required");
		}
		Path safePath = resolveExistingPacketPath(filePath, contextKey);
		byte[] data = Base64.decode(base64data.getBytes(StandardCharsets.UTF_8));
		try (RandomAccessFile accessor = new RandomAccessFile(safePath.toFile(), "rws")) {
			if (offset < 0 || offset > accessor.length()) {
				throw new ServiceException(HttpStatus.BAD_REQUEST, "WRITE_TO_FILE_FAIL", null, "offset is out of range");
			}
			accessor.seek(offset);
			accessor.write(data);
		}
		return safePath.toString();
	}

	public String execute(String testcaseId, boolean bSync) {
		String result = "Success";
		Properties props = new Properties();

		logger.info("execute Testcase:" + testcaseId);

		try (InputStream input = new FileInputStream(propertyPath)) {
			props.load(input);
			if (props.containsKey(testcaseId)) {
				String testcaseFilePath = props.get(testcaseId).toString();
				Path filePath = Path.of(testcaseFilePath);

				ProcessBuilder pb = new ProcessBuilder("cmd", "/c", filePath.getFileName().toString());
				File dir = filePath.getParent().toFile();
				pb.directory(dir);
				Process p = pb.start();
				logger.info("Exec Testcase:" + testcaseId + ":" + "folder:" + dir.toString() + ":"
						+ filePath.getFileName().toString());
				if (bSync) {
					try {
						p.waitFor();
						logger.info("Exec Testcase:" + testcaseId + " execution completed");
					} catch (InterruptedException e) {
						logger.error(e.getMessage());
						Thread.currentThread().interrupt();
					}
				}
			} else
				result = "{Failed : testcaseID not found}";

		} catch (IOException e) {
			logger.error(e.getMessage());
			result = "{Failed}";
		}
		return result;
	}

	public String storeFile(MultipartFile file) throws IOException {
		String fileExtension = "";
		String originalFileName = StringUtils.cleanPath(file.getOriginalFilename());
		fileExtension = originalFileName.substring(originalFileName.lastIndexOf("."));
		File uploadFolder = new File(uploadPath);
		if (!uploadFolder.exists() || !uploadFolder.isDirectory()) {
			uploadFolder.mkdir();
		}
		String fileName = UUID.randomUUID().toString() + fileExtension;
		Path targetLocation = Path.of(uploadPath + "/" + fileName);

		CommonUtil.copyMultipartFileWithBuffer(file, targetLocation);
		return targetLocation.toString();
	}

	public String generatekey(String contextKey, String machineId) {
		if (machineId == null || !SAFE_MACHINE_ID.matcher(machineId).matches()) {
			throw new ServiceException(HttpStatus.BAD_REQUEST, "INVALID_MACHINE_ID");
		}
		try {
			KeyPairGenerator keyGenerator = KeyPairGenerator.getInstance("RSA");
			keyGenerator.initialize(2048, new SecureRandom());
			final KeyPair keypair = keyGenerator.generateKeyPair();
			Path keyFile = resolvePrivateKeyPath(machineId);
			Files.createDirectories(keyFile.getParent());
			Files.write(keyFile, keypair.getPrivate().getEncoded());
			return java.util.Base64.getEncoder().encodeToString(keypair.getPublic().getEncoded());
		} catch (ServiceException se) {
			throw se;
		} catch (Exception e) {
			logger.error("generatekey", e);
			throw new ServiceException(HttpStatus.INTERNAL_SERVER_ERROR, "GENERATE_KEY_FAIL", null, e);
		}
	}

	private Path resolvePrivateKeyPath(String machineId) {
		if (personaConfigPath == null || personaConfigPath.isBlank()) {
			throw new ServiceException(HttpStatus.INTERNAL_SERVER_ERROR, "GENERATE_KEY_FAIL", null,
					"persona config path is not configured");
		}
		Path keysDir = Paths.get(personaConfigPath, PRIVATE_KEYS_DIR).toAbsolutePath().normalize();
		Path keyFile = keysDir.resolve(machineId + ".reg.key").normalize();
		if (!keyFile.startsWith(keysDir) || keyFile.toString().contains("..")) {
			throw new ServiceException(HttpStatus.BAD_REQUEST, "INVALID_KEY_PATH");
		}
		return keyFile;
	}

	/**
	 * Packet corruption writes only into an existing file under a context scratch
	 * directory ({@code packets_}) or the context mount temp. Arbitrary paths are rejected.
	 */
	private Path resolveExistingPacketPath(String filePath, String contextKey) throws IOException {
		if (filePath == null || filePath.isBlank() || filePath.contains("..")) {
			throw new ServiceException(HttpStatus.BAD_REQUEST, "WRITE_TO_FILE_FAIL", null, "invalid file path");
		}
		Path resolved = Paths.get(filePath).toAbsolutePath().normalize();
		if (resolved.toString().contains("..")) {
			throw new ServiceException(HttpStatus.BAD_REQUEST, "WRITE_TO_FILE_FAIL", null, "invalid file path");
		}
		Path matchedRoot = findWriteRoot(resolved, contextKey);
		if (matchedRoot == null || !resolved.startsWith(matchedRoot.toAbsolutePath().normalize())) {
			throw new ServiceException(HttpStatus.BAD_REQUEST, "WRITE_TO_FILE_FAIL", null,
					"file path is outside allowed packet directories");
		}
		if (!Files.isRegularFile(resolved)) {
			throw new ServiceException(HttpStatus.BAD_REQUEST, "WRITE_TO_FILE_FAIL", null, "file does not exist");
		}
		Path real;
		Path realRoot;
		try {
			real = resolved.toRealPath();
			realRoot = matchedRoot.toRealPath();
		} catch (IOException e) {
			throw new ServiceException(HttpStatus.BAD_REQUEST, "WRITE_TO_FILE_FAIL", null,
					"file path is outside allowed packet directories");
		}
		if (!real.startsWith(realRoot)) {
			throw new ServiceException(HttpStatus.BAD_REQUEST, "WRITE_TO_FILE_FAIL", null,
					"file path is outside allowed packet directories");
		}
		return real;
	}

	private Path findWriteRoot(Path candidate, String contextKey) {
		if (contextKey != null && !contextKey.isBlank()) {
			Object packets = VariableManager.getVariableValue(contextKey, PACKETS_TEMP_KEY);
			if (packets != null) {
				for (String segment : packets.toString().split(",")) {
					String trimmed = segment.trim();
					if (trimmed.isEmpty()) {
						continue;
					}
					Path root = Paths.get(trimmed).toAbsolutePath().normalize();
					if (candidate.startsWith(root)) {
						return root;
					}
				}
			}
			Object mount = VariableManager.getVariableValue(contextKey, "mountPath");
			Object temp = VariableManager.getVariableValue(contextKey, "mosip.test.temp");
			if (mount != null && temp != null && !(mount.toString().isBlank() && temp.toString().isBlank())) {
				Path ctxTemp = Paths.get(mount.toString() + temp.toString()).toAbsolutePath().normalize();
				if (candidate.startsWith(ctxTemp)) {
					return ctxTemp;
				}
			}
		}
		return null;
	}
}
