package io.mosip.testrig.dslrig.dataprovider.preparation;


import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.Hashtable;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.Stack;
import java.util.regex.Pattern;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.mvel2.MVEL;
import org.mvel2.integration.VariableResolverFactory;
import org.mvel2.integration.impl.MapVariableResolverFactory;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.fasterxml.jackson.annotation.JsonInclude.Include;
import com.fasterxml.jackson.databind.ObjectMapper;

import io.mosip.testrig.dslrig.dataprovider.ResidentDataProvider;
import io.mosip.testrig.dslrig.dataprovider.models.ApplicationConfigIdSchema;
import io.mosip.testrig.dslrig.dataprovider.models.DynamicFieldModel;
import io.mosip.testrig.dslrig.dataprovider.models.DynamicFieldValueModel;
import io.mosip.testrig.dslrig.dataprovider.models.LocationHierarchyModel;
import io.mosip.testrig.dslrig.dataprovider.models.MosipBiometricAttributeModel;
import io.mosip.testrig.dslrig.dataprovider.models.MosipBiometricTypeModel;
import io.mosip.testrig.dslrig.dataprovider.models.MosipDocCategoryModel;
import io.mosip.testrig.dslrig.dataprovider.models.MosipDocTypeModel;
import io.mosip.testrig.dslrig.dataprovider.models.MosipGenderModel;
import io.mosip.testrig.dslrig.dataprovider.models.MosipIDSchema;
import io.mosip.testrig.dslrig.dataprovider.models.MosipIdentity;
import io.mosip.testrig.dslrig.dataprovider.models.MosipIndividualTypeModel;
import io.mosip.testrig.dslrig.dataprovider.models.MosipLanguage;
import io.mosip.testrig.dslrig.dataprovider.models.MosipLocationModel;
import io.mosip.testrig.dslrig.dataprovider.models.MosipPreRegLoginConfig;
import io.mosip.testrig.dslrig.dataprovider.models.ResidentModel;
import io.mosip.testrig.dslrig.dataprovider.models.SchemaRule;
import io.mosip.testrig.dslrig.dataprovider.test.CreatePersona;
import io.mosip.testrig.dslrig.dataprovider.util.CommonUtil;
import io.mosip.testrig.dslrig.dataprovider.util.DataProviderConstants;
import io.mosip.testrig.dslrig.dataprovider.util.Gender;
import io.mosip.testrig.dslrig.dataprovider.util.ResidentAttribute;
import io.mosip.testrig.dslrig.dataprovider.util.RestClient;
import io.mosip.testrig.dslrig.dataprovider.util.internalapi.InternalApiLogCollector;
import io.mosip.testrig.dslrig.dataprovider.util.internalapi.InternalApiManualRecorder;
import io.mosip.testrig.dslrig.dataprovider.variables.VariableManager;
import io.restassured.response.Response;

public  class MosipMasterData {
	private static final Logger logger = LoggerFactory.getLogger(MosipMasterData.class);
	public static String RUN_CONTEXT = "run_context";

	private static final String[] STANDARD_DOC_CATEGORIES = { "POA", "POI", "POE", "POR", "COE" };

	public static List<MosipBiometricAttributeModel> getBiometricAttrByTypes(String bioType,String lang,String contextKey){

		List<MosipBiometricAttributeModel> biotypes =null;

		String url = VariableManager.getVariableValue(contextKey,"urlBase").toString() +
				VariableManager.getVariableValue(VariableManager.NS_DEFAULT,"biometricAttributes").toString();
		url = url + lang + "/" + bioType;
		try {
			JSONObject resp = RestClient.get(url,new JSONObject() , new JSONObject(),contextKey);
			if(resp != null) {
				JSONArray langArray = resp.getJSONArray("biometricattributes");
				ObjectMapper objectMapper = new ObjectMapper();

				 biotypes = objectMapper.readValue(langArray.toString(), 
						objectMapper.getTypeFactory().constructCollectionType(List.class, MosipBiometricAttributeModel.class));
			}
		} catch (Exception e) {
			logger.error(e.getMessage());
		}
        return  biotypes;


	}


	public static List<MosipBiometricTypeModel> getBiometricTypes(String contextKey){

		List<MosipBiometricTypeModel> biotypes =null;

		String url = VariableManager.getVariableValue(contextKey,"urlBase").toString() +
				VariableManager.getVariableValue(VariableManager.NS_DEFAULT,"biometricTypes").toString();
		try {
			JSONObject resp = RestClient.get(url,new JSONObject() , new JSONObject(),contextKey);
			if(resp != null) {
				JSONArray langArray = resp.getJSONArray("biometrictypes");
				ObjectMapper objectMapper = new ObjectMapper();

				 biotypes = objectMapper.readValue(langArray.toString(), 
						objectMapper.getTypeFactory().constructCollectionType(List.class, MosipBiometricTypeModel.class));
			}
		} catch (Exception e) {
			logger.error(e.getMessage());
		}
        return  biotypes;


	}
	public static List<MosipLanguage> getConfiguredLanguages(String contextKey) {
		List<MosipLanguage> langs =null;

		String url = VariableManager.getVariableValue(contextKey,"urlBase").toString() +VariableManager.getVariableValue(VariableManager.NS_DEFAULT,"languages").toString();
		String run_context = VariableManager.getVariableValue(contextKey,"urlBase").toString() + RUN_CONTEXT;
		Object o = MosipDataSetup.getCache(url,run_context);
		if(o != null)
			return( (List<MosipLanguage>) o);

		try {
			JSONObject resp = RestClient.get(url,new JSONObject() , new JSONObject(),contextKey);
			if(resp != null) {
				JSONArray langArray = resp.getJSONArray("languages");
				ObjectMapper objectMapper = new ObjectMapper();

				langs = objectMapper.readValue(langArray.toString(), 
						objectMapper.getTypeFactory().constructCollectionType(List.class, MosipLanguage.class));

				MosipDataSetup.setCache(url, langs,run_context);
			}
		} catch (Exception e) {
			logger.error(e.getMessage());
		}
        return langs;

	}

	public static Hashtable<String,List<DynamicFieldModel>> getAllDynamicFields(String contextKey) {

		Hashtable<String,List<DynamicFieldModel>> tblDynaFieldsLang = new Hashtable<String,List<DynamicFieldModel>>();


		String url = VariableManager.getVariableValue(contextKey,"urlBase").toString() +
				VariableManager.getVariableValue(VariableManager.NS_DEFAULT,"dynamicFields").toString();
	String run_context = VariableManager.getVariableValue(contextKey,"urlBase").toString() + RUN_CONTEXT;
		Object o = MosipDataSetup.getCache(url,run_context);
		if(o != null)
			return( (Hashtable<String,List<DynamicFieldModel>>) o);

		int pageno = 0;
		int nPages = 0;
		do {
			try {
				List<DynamicFieldModel> lstDynamicFieldsPart = null;
				String urlQuery = url + "?pageNumber="+ pageno;
				JSONObject resp = RestClient.get(urlQuery,new JSONObject() , new JSONObject(),contextKey);
				if(resp != null) {

					pageno = resp.getInt("pageNo");
					nPages = resp.getInt("totalPages");

					JSONArray dynaFields = resp.getJSONArray("data");
					ObjectMapper objectMapper = new ObjectMapper();

					lstDynamicFieldsPart = objectMapper.readValue(dynaFields.toString(), 
							objectMapper.getTypeFactory().constructCollectionType(List.class, DynamicFieldModel.class));

					if(lstDynamicFieldsPart.size() ==0)
						break;
					for(DynamicFieldModel m: lstDynamicFieldsPart) {
						List<DynamicFieldModel> lst = tblDynaFieldsLang.get(m.getLangCode());
						if(lst == null) {
							lst = new ArrayList<DynamicFieldModel>();
							tblDynaFieldsLang.put(m.getLangCode(), lst);
						}
						lst.add(m);

					}
					MosipDataSetup.setCache(url, tblDynaFieldsLang,run_context);

					pageno++;
				}
			} catch (Exception e) {
					logger.error(e.getMessage());
			}
		}while(pageno <= nPages);


		return tblDynaFieldsLang;
	}
	public static HashMap<String,LocationHierarchyModel[]> getAllLocationHierarchies(String contextKey) {

		HashMap<String,LocationHierarchyModel[]> locationHierarchies = new HashMap<String,LocationHierarchyModel[]>();
		List<MosipLanguage> langs =  getConfiguredLanguages(contextKey);
		if(langs != null) {
			langs.forEach( (l) ->{
				try {
					LocationHierarchyModel[] locationPerLanguage = getLocationHierarchy(l.getCode(),contextKey);
					locationHierarchies.put(l.getCode(), locationPerLanguage);
				}catch(Exception ex) {
					logger.error("Failed to get LocationHierarchyModel" + ex.getMessage());
				}
			});
        }
		else {
			 logger.error("Failed to get configured languages");
		}

		return locationHierarchies;
	}
	public static LocationHierarchyModel[] getLocationHierarchy(String langCode,String contextKey) {

		LocationHierarchyModel [] locationHierarchy = null;

		List<LocationHierarchyModel> locHierarchy =null;

		String url = VariableManager.getVariableValue(contextKey,"urlBase").toString() +
				VariableManager.getVariableValue(VariableManager.NS_DEFAULT,"locationhierarchy").toString();
		String run_context = MosipDataSetup.getRunContextNamespace(contextKey);
		String cacheKey = url + langCode;
		Object o = MosipDataSetup.getCache(cacheKey, run_context);
		if(o != null)
			return( (LocationHierarchyModel[]) o);

		try {
			JSONObject resp = RestClient.get(url+ langCode,new JSONObject() , new JSONObject(),contextKey);

			if(resp != null) {
				JSONArray langArray = resp.getJSONArray("locationHierarchyLevels");
				ObjectMapper objectMapper = new ObjectMapper();
				locHierarchy = objectMapper.readValue(langArray.toString(), 
						objectMapper.getTypeFactory().constructCollectionType(List.class, LocationHierarchyModel.class));
				if(locHierarchy != null) {
					locationHierarchy = new LocationHierarchyModel[ locHierarchy.size()];
					int index = 0;
					for (LocationHierarchyModel object : locHierarchy) {
						if(object.getIsActive()) {
							locationHierarchy[index] = object;
							index++;


						}
					}
				}

				MosipDataSetup.setCache(cacheKey, locationHierarchy, run_context);

			}
		} catch (Exception e) {
			logger.error(e.getMessage());
		}
		return locationHierarchy;

	}
	public static List<MosipLocationModel> getImmedeateChildren(String locCode, String langCode,String contextKey){

		List<MosipLocationModel> locList = null;

		String url = VariableManager.getVariableValue(contextKey,"urlBase").toString() +
		"v1/masterdata/locations/immediatechildren/";
		url = url+ locCode + "/" + langCode ;
		String run_context = MosipDataSetup.getRunContextNamespace(contextKey);
		Object o = MosipDataSetup.getCache(url, run_context);
		if(o != null)
			return( (List<MosipLocationModel>) o);

		try {
			JSONObject resp = RestClient.get(url,new JSONObject() , new JSONObject(),contextKey);
			JSONArray locArray = resp.getJSONArray("locations");

			if(locArray != null) {
				ObjectMapper objectMapper = new ObjectMapper();
				locList = objectMapper.readValue(locArray.toString(), 
					objectMapper.getTypeFactory().constructCollectionType(List.class, MosipLocationModel.class));

				List<MosipLocationModel> newLocList = new ArrayList<MosipLocationModel>(); 
				for(MosipLocationModel lm: locList) {
					if(lm.getIsActive())
						newLocList.add(lm);
				}
				locList = newLocList;
				MosipDataSetup.setCache(url, locList,run_context);
			}
		} catch (Exception e) {
			if(RestClient.isDebugEnabled(contextKey))
			     logger.error(e.getMessage());
		}
		return locList;

	}

	public static MosipPreRegLoginConfig getPreregLoginConfig(String contextKey) {
		MosipPreRegLoginConfig config = new MosipPreRegLoginConfig();
		try {
			config.setMosip_country_code(getValueFromActuators("mosip.country.code",contextKey));
		} catch (Exception e) {

		}
		try {
			config.setMandatory_languages(getValueFromActuators("mosip.mandatory-languages",contextKey));
		} catch (Exception e) {

		}
		try {
			config.setMin_languages_count(getValueFromActuators("mosip.min-languages.count",contextKey));
		} catch (Exception e) {

		}
		try {
			config.setOptional_languages(getValueFromActuators("mosip.optional-languages",contextKey));
		} catch (Exception e) {

		}
		try {
			config.setMosip_id_validation_identity_dateOfBirth(
					getValueFromActuators("mosip.id.validation.identity.dateOfBirth",contextKey));
		} catch (Exception e) {

		}

		try {
			config.setMosip_primary_language(getValueFromActuators("mosip.primary-language",contextKey));
		} catch (Exception e) {

		}

		try {
			config.setPreregistration_documentupload_allowed_file_type(
					getValueFromActuators("preregistration.documentupload.allowed.file.type",contextKey));
		} catch (Exception e) {

		}
		return config;
	}

	public static JSONArray idaActuatorResponseArray = null;

	public static String getValueFromActuators(String key, String contextKey) {
		String section = "/mosip-config/application-default.properties";
		String url = VariableManager.getVariableValue(contextKey, "urlBase").toString()
				+ VariableManager.getVariableValue(VariableManager.NS_DEFAULT, "actuatorMasterDataEndpoint").toString();
		String value = null;
		try {
			if (idaActuatorResponseArray == null) {
				JSONObject responseJson = RestClient.getWithoutAuth(url, new JSONObject(), new JSONObject(), contextKey);
				idaActuatorResponseArray = responseJson.getJSONArray("propertySources");
			}
			logger.info("idaActuatorResponseArray=" + idaActuatorResponseArray);

			for (int i = 0, size = idaActuatorResponseArray.length(); i < size; i++) {
				org.json.JSONObject eachJson = idaActuatorResponseArray.getJSONObject(i);
				if (eachJson.get("name").toString().contains(section)) {
					value = eachJson.getJSONObject("properties").getJSONObject(key).get("value").toString();
					logger.info("value=" + value);
					break;
				}
			}

			return value;
		} catch (Exception e) {
			logger.error(e.toString());
			return value;
		}

	}
	public static  ApplicationConfigIdSchema getAppConfigIdSchema(String contextKey) {
		ApplicationConfigIdSchema config = new ApplicationConfigIdSchema();

		String url = VariableManager.getVariableValue(contextKey,"urlBase").toString() +
				VariableManager.getVariableValue(contextKey,"applicaionconfig").toString();
		String run_context = VariableManager.getVariableValue(contextKey,"urlBase").toString() + RUN_CONTEXT;
		Object o = MosipDataSetup.getCache(url,run_context);
		if(o != null)
			return( (ApplicationConfigIdSchema) o);


		try {
			JSONObject resp = RestClient.get(url,new JSONObject() , new JSONObject(),contextKey);


			if(resp != null) {
				JSONObject idSchemaObject = resp.getJSONObject("idSchema");
				if(idSchemaObject != null) {
					ObjectMapper objectMapper = new ObjectMapper();
					config = objectMapper.readValue(idSchemaObject.toString(), ApplicationConfigIdSchema.class);
					MosipDataSetup.setCache(url, config,run_context);
				}

			}
		} catch (Exception e) {
			logger.error(e.getMessage());
		}
		return config;
	}

	public  static List<MosipLocationModel> getLocationsByLevel(String level,String contextKey) {
		List<MosipLocationModel> locList = null;

		String url = VariableManager.getVariableValue(contextKey,"urlBase").toString() +
				VariableManager.getVariableValue(VariableManager.NS_DEFAULT,"locationbylevel").toString();
		url = url+ level ;
		String run_context = VariableManager.getVariableValue(contextKey,"urlBase").toString() + RUN_CONTEXT;
		Object o = MosipDataSetup.getCache(url,run_context);
		if(o != null)
			return( (List<MosipLocationModel>) o);

		try {
			JSONObject resp = RestClient.get(url,new JSONObject() , new JSONObject(),contextKey);
			JSONArray locArray = resp.getJSONArray("locations");

			if(locArray != null) {
				ObjectMapper objectMapper = new ObjectMapper();
				locList = objectMapper.readValue(locArray.toString(), 
					objectMapper.getTypeFactory().constructCollectionType(List.class, MosipLocationModel.class));

				List<MosipLocationModel> newLocList = new ArrayList<MosipLocationModel>(); 
				for(MosipLocationModel lm: locList) {
					if(lm.getIsActive())
						newLocList.add(lm);
				}
				locList = newLocList;
				MosipDataSetup.setCache(url, locList,run_context);
			}
		} catch (Exception e) {
			logger.error(e.getMessage());
		}
		return locList;
	}

	 static JSONObject genQueryParams() throws JSONException {
		JSONObject queryParams = new JSONObject();

        queryParams.put("orderBy", "desc");
        queryParams.put("pageNumber", 0);
        queryParams.put("pageSize", 50);
        queryParams.put("sortBy", "cr_dtimes");

        return queryParams;
	}

	 static JSONObject genIDSchemaAllQueryParams() throws JSONException {
		JSONObject queryParams = new JSONObject();
		queryParams.put("orderBy", "desc");
		queryParams.put("pageNumber", 0);
		queryParams.put("pageSize", 10);
		queryParams.put("sortBy", "cr_dtimes");

		return queryParams;
	}

	 private static JSONArray getRequiredFileds(JSONObject resp) {

			String schemaJson = resp.getString("schemaJson");

			JSONArray jsonArray = null;
			if(schemaJson != null && !schemaJson.equals("")) {


				schemaJson =schemaJson.replaceAll(Pattern.quote("\\\""), "\"");

				JSONObject schemaObj = new JSONObject(schemaJson);
				JSONObject identityObj = schemaObj.getJSONObject("properties").getJSONObject("identity");
				JSONObject identityProps = identityObj.getJSONObject("properties");
				jsonArray = identityObj.getJSONArray("required");
			}
			return jsonArray;

	 }
	 private static JSONObject getIdentityPropsFromIDSchema(JSONObject resp) {

			String schemaJson = resp.getString("schemaJson");

			JSONObject identityProps = null;

			if(schemaJson != null && !schemaJson.equals("")) {
				schemaJson =schemaJson.replaceAll(Pattern.quote("\\\""), "\"");

				JSONObject schemaObj = new JSONObject(schemaJson);
				JSONObject identityObj = schemaObj.getJSONObject("properties").getJSONObject("identity");
				identityProps = identityObj.getJSONObject("properties");

			}
			return identityProps;

	 }

	public static String getIDSchemaSchemaLatestVersion(String contextKey) {
		try {
			JSONObject resp = fetchIdSchemaLatestResponse(contextKey);
			if (resp != null) {
				return resp.getString("schemaJson");
			}
		} catch (Exception e) {
			logger.error(e.getMessage());
		}
		return null;
	}
	public static void test1() {

		logger.info("Hello");

	}

	public static Hashtable<Double, Properties> getIDSchemaLatestVersion(String contextKey) {
	    Hashtable<Double, Properties> tbl = new Hashtable<>();
	    String url = getIdSchemaLatestUrl(contextKey);
	    String run_context = VariableManager.getVariableValue(contextKey, "urlBase").toString() + RUN_CONTEXT;
	    String processKey = resolveIdSchemaProcessKey(contextKey);
	    String parsedCacheKey = idSchemaLatestParsedCacheKey(url, processKey);
	    Object o = MosipDataSetup.getCache(parsedCacheKey, run_context);
	    if (o != null) {
	        return (Hashtable<Double, Properties>) o;
	    }
	    try {
	        JSONObject resp = fetchIdSchemaLatestResponse(contextKey);
	        if (resp == null) {
	            return tbl;
	        }
	        JSONArray idSchema = new JSONArray();
	        double schemaVersion = 0.0;
	        String schemaTitle = "";
	        JSONArray screens = resolveScreens(resp, processKey);
	        if (screens == null || screens.length() == 0) {
	            String detail = idSchemaUnavailableMessage(url, processKey, resp);
	            logger.error(detail);
	            recordIdSchemaFailure(contextKey, url, detail);
	            return tbl;
	        }
	        for (int i = 0; i < screens.length(); i++) {
	            JSONArray fields = screens.getJSONObject(i).getJSONArray("fields");
	            for (int j = 0; j < fields.length(); j++) {
	                idSchema.put(fields.getJSONObject(j));
	            }
	        }
	        logger.info(idSchema.toString());
	        schemaVersion = resp.getDouble("idVersion");
	        schemaTitle = resp.getString("title");

	        idSchema.put(createField("IDSchemaVersion", "ID Schema Version", "number", true));
	        idSchema.put(createField("UIN", "UIN", "string", false));
	        if (idSchema.length() > 0) {
	            List<MosipIDSchema> listSchema = new ArrayList<>();
	            ObjectMapper objectMapper = new ObjectMapper();
	            objectMapper.setSerializationInclusion(Include.NON_NULL);
	            for (int i = 0; i < idSchema.length(); i++) {
	                JSONObject schemaJson = idSchema.getJSONObject(i);
	                if (schemaJson.get("type").equals("array")) {

	                    JSONArray nestedArray = schemaJson.getJSONArray("fields");
	                    for (int k = 0; k < nestedArray.length(); k++) {
	                        MosipIDSchema schema = objectMapper.readValue(nestedArray.getJSONObject(k).toString(), MosipIDSchema.class);
	                        listSchema.add(schema);
	                    }
	                } else {
	                    MosipIDSchema schema = objectMapper.readValue(schemaJson.toString(), MosipIDSchema.class);
	                    listSchema.add(schema);
	                }
	            }
	            List<String> requiredAttributes = new ArrayList<>();
	            JSONObject idschemaProps = getIdentityPropsFromIDSchema(resp);
	            if (idschemaProps != null) {
	                Iterator<String> propNames = idschemaProps.keys();
	                while (propNames.hasNext()) {
	                    String key = propNames.next();
	                    requiredAttributes.add(key);
	                }
	                Properties prop = new Properties();
	                prop.put("schemaList", listSchema);
	                prop.put("requiredAttributes", requiredAttributes);
	                tbl.put(schemaVersion, prop);
	                MosipDataSetup.setCache(parsedCacheKey, tbl, run_context);
	            }
	        }
	    } catch (Exception e) {
	        logger.error("Error processing ID schema: " + e.getMessage(), e);
	    }
	    return tbl;
	}

	/**
	 * Same as {@link #getIDSchemaLatestVersion(String)} but fails with the URL and what the response
	 * actually contained, instead of letting callers hit an empty table.
	 */
	public static Hashtable<Double, Properties> requireIDSchemaLatestVersion(String contextKey) {
		Hashtable<Double, Properties> tbl = getIDSchemaLatestVersion(contextKey);
		if (tbl == null || tbl.isEmpty()) {
			throw new IllegalStateException(idSchemaUnavailableMessage(getIdSchemaLatestUrl(contextKey),
					resolveIdSchemaProcessKey(contextKey), fetchIdSchemaLatestResponse(contextKey)));
		}
		return tbl;
	}

	private static String idSchemaUnavailableMessage(String url, String processKey, JSONObject resp) {
		StringBuilder sb = new StringBuilder("ID schema is unusable: GET ").append(url);
		if (resp == null) {
			return sb.append(" failed or returned no body (see the failed call in the internal API log)").toString();
		}
		sb.append(" returned no form screens for ").append(processKey)
				.append(" (expected response.").append(processKey).append(".screens[*].fields).");
		Object errors = resp.opt("errors");
		if (errors instanceof JSONArray && ((JSONArray) errors).length() > 0) {
			sb.append(" Response errors: ").append(truncate(errors.toString(), 500)).append('.');
		}
		List<String> processBlocks = new ArrayList<>();
		for (String key : resp.keySet()) {
			if (key.endsWith("Process")) {
				JSONObject block = resp.optJSONObject(key);
				JSONArray blockScreens = block == null ? null : block.optJSONArray("screens");
				processBlocks.add(key + "=" + (blockScreens == null ? "no screens" : blockScreens.length() + " screens"));
			}
		}
		sb.append(" Process blocks: ").append(processBlocks.isEmpty() ? "none" : processBlocks).append('.');
		sb.append(" Top-level keys: ").append(new ArrayList<>(resp.keySet())).append('.');
		sb.append(" The response is cached for the run; restart packet creator after fixing the schema.");
		return sb.toString();
	}

	private static void recordIdSchemaFailure(String contextKey, String url, String detail) {
		try {
			boolean alreadyRecorded = InternalApiLogCollector.snapshot(contextKey).stream()
					.anyMatch(e -> url.equals(e.getUrl()) && detail.equals(e.getErrorMessage()));
			if (!alreadyRecorded) {
				InternalApiManualRecorder.recordFailure(contextKey, "GET", url, "", "", detail);
			}
		} catch (Exception e) {
			logger.debug("Could not record idschema failure for {}: {}", contextKey, e.getMessage());
		}
	}

	private static String truncate(String value, int max) {
		return value.length() <= max ? value : value.substring(0, max) + "...";
	}

	private static JSONArray resolveScreens(JSONObject resp, String processKey) {
		if (resp == null) {
			return null;
		}
		JSONArray screens = screensOf(resp, processKey);
		if (screens != null) {
			return screens;
		}

		String preferredKey = standardProcessKey(processKey);
		screens = screensOf(resp, preferredKey);
		if (screens != null) {
			logger.info("idschema/latest has no {}. Using {} for this packet", processKey, preferredKey);
			return screens;
		}

		JSONArray rootScreens = resp.optJSONArray("screens");
		if (rootScreens != null && rootScreens.length() > 0) {
			return rootScreens;
		}

		Iterator<String> keys = resp.keys();
		while (keys.hasNext()) {
			String key = keys.next();
			if (!key.endsWith("Process")) {
				continue;
			}
			screens = screensOf(resp, key);
			if (screens != null) {
				logger.info("Using fallback process block {} for idschema/latest", key);
				return screens;
			}
		}
		return null;
	}

	private static JSONArray screensOf(JSONObject resp, String processKey) {
		if (resp == null || processKey == null || processKey.isBlank()) {
			return null;
		}
		JSONObject processObject = resp.optJSONObject(processKey);
		if (processObject == null) {
			return null;
		}
		JSONArray screens = processObject.optJSONArray("screens");
		if (screens == null || screens.length() == 0) {
			return null;
		}
		return screens;
	}

	/**
	 * A flow-specific key such as {@code crvs_newProcess} has no block on some environments.
	 * The normal packet block is the same key with the flow prefix removed: {@code newProcess}.
	 */
	private static String standardProcessKey(String processKey) {
		if (processKey == null) {
			return null;
		}
		int split = processKey.lastIndexOf('_');
		if (split < 0 || split == processKey.length() - 1) {
			return null;
		}
		return processKey.substring(split + 1);
	}

	private static String getIdSchemaLatestUrl(String contextKey) {
		return VariableManager.getVariableValue(contextKey, "urlBase").toString()
				+ VariableManager.getVariableValue(VariableManager.NS_DEFAULT, "idschemaapi").toString();
	}

	private static String resolveIdSchemaProcessKey(String contextKey) {
		String process = "NEW";
		try {
			Object processObj = VariableManager.getVariableValue(contextKey, "process");
			if (processObj != null && !processObj.toString().isBlank()) {
				process = processObj.toString();
			}
		} catch (Exception e) {
			logger.debug("process not set for {}, defaulting to NEW", contextKey);
		}
		if (process.equalsIgnoreCase("LOST") || process.equalsIgnoreCase("UPDATE")) {
			process = "NEW";
		}
		return process.toLowerCase().trim() + "Process";
	}

	private static String idSchemaLatestResponseCacheKey(String url) {
		return url + "#idschemaLatestResponse";
	}

	private static String idSchemaLatestParsedCacheKey(String url, String processKey) {
		return url + "#idschemaLatestParsed#" + processKey;
	}

	/**
	 * Single HTTP GET to {@code v1/masterdata/idschema/latest} per run (cached in {@code urlBase + run_context}).
	 */
	private static JSONObject fetchIdSchemaLatestResponse(String contextKey) {
		String url = getIdSchemaLatestUrl(contextKey);
		String run_context = VariableManager.getVariableValue(contextKey, "urlBase").toString() + RUN_CONTEXT;
		String cacheKey = idSchemaLatestResponseCacheKey(url);
		Object cached = MosipDataSetup.getCache(cacheKey, run_context);
		if (cached instanceof JSONObject) {
			return (JSONObject) cached;
		}
		try {
			JSONObject resp = RestClient.get(url, genQueryParams(), new JSONObject(), contextKey);
			if (resp != null) {
				MosipDataSetup.setCache(cacheKey, resp, run_context);
			}
			return resp;
		} catch (Exception e) {
			logger.error("GET idschema/latest failed for {}: {}", url, e.getMessage());
			return null;
		}
	}

	private static String buildUrl(String baseUrl, String apiPath) {
	    if (baseUrl.endsWith("/") && apiPath.startsWith("/")) {
	        return baseUrl + apiPath.substring(1);
	    }
	    if (!baseUrl.endsWith("/") && !apiPath.startsWith("/")) {
	        return baseUrl + "/" + apiPath;
	    }
	    return baseUrl + apiPath;
	}

	private static String getIDSchemaAllUrl(String contextKey) {
	    Object idschemaApiAll = VariableManager.getVariableValue(VariableManager.NS_DEFAULT, "idschemaapiAll");
	    String apiPath = idschemaApiAll == null ? "/v1/masterdata/idschema/all" : idschemaApiAll.toString();
	    return buildUrl(VariableManager.getVariableValue(contextKey, "urlBase").toString(), apiPath);
	}

	private static JSONObject getOldIDSchemaObject(String contextKey) {
	    String url = getIDSchemaAllUrl(contextKey);
	    String run_context = VariableManager.getVariableValue(contextKey, "urlBase").toString() + RUN_CONTEXT;
	    String cacheKey = url + "#oldIDSchema";
	    Object o = MosipDataSetup.getCache(cacheKey, run_context);
	    if (o != null) {
	        return (JSONObject) o;
	    }

	    try {
	        JSONObject resp = RestClient.get(url, genIDSchemaAllQueryParams(), new JSONObject(), contextKey);
	        JSONArray dataArray = resp.optJSONArray("data");
	        if (dataArray == null || dataArray.length() < 2) {
	            logger.warn("Old ID schema is not available. Total schemas found: {}",
	                    dataArray == null ? 0 : dataArray.length());
	            return null;
	        }

	        JSONObject latestSchema = null;
	        JSONObject oldSchema = null;
	        double latestVersion = Double.NEGATIVE_INFINITY;
	        double oldVersion = Double.NEGATIVE_INFINITY;

	        for (int i = 0; i < dataArray.length(); i++) {
	            JSONObject item = dataArray.getJSONObject(i);
	            double version = item.optDouble("idVersion", Double.NaN);
	            if (Double.isNaN(version)) {
	                continue;
	            }
	            if (version > latestVersion) {
	                oldSchema = latestSchema;
	                oldVersion = latestVersion;
	                latestSchema = item;
	                latestVersion = version;
	            } else if (version < latestVersion && version > oldVersion) {
	                oldSchema = item;
	                oldVersion = version;
	            }
	        }

	        if (oldSchema == null) {
	            oldSchema = dataArray.getJSONObject(1);
	        }
	        return oldSchema;
	    } catch (Exception e) {
	        logger.error("Error processing old ID schema: " + e.getMessage(), e);
	    }
	    return null;
	}

	public static double getIDSchemaOldVersion(String contextKey) {
	    JSONObject oldSchema = getOldIDSchemaObject(contextKey);
	    if (oldSchema == null) {
	        return 0.0;
	    }
	    return oldSchema.optDouble("idVersion", 0.0);
	}

	public static String getIDSchemaOld(String contextKey) {
	    JSONObject oldSchema = getOldIDSchemaObject(contextKey);
	    if (oldSchema == null) {
	        return "";
	    }
	    return oldSchema.optString("schemaJson", "");
	}

	public static String getIDSchemaALL(String contextKey) {
	    String url = getIDSchemaAllUrl(contextKey);

	    String selectedSchemaJson = "";
	    double maxVersion = -1.0;

	    try {
	        JSONObject resp = RestClient.get(url, genQueryParams(), new JSONObject(), contextKey);
	        JSONArray dataArray = resp.getJSONArray("data");

	        for (int i = 0; i < dataArray.length(); i++) {
	            JSONObject item = dataArray.getJSONObject(i);
	            double version = item.optDouble("idVersion", 0.0);

	            if (version > maxVersion) {
	                maxVersion = version;
	                selectedSchemaJson = item.optString("schemaJson", "");
	            }
	        }

	    } catch (Exception e) {
	        logger.error("Error processing ID schema: " + e.getMessage(), e);
	    }

	    return selectedSchemaJson;
	}


	private static JSONObject createField(String id, String description, String type, boolean required) {
	    JSONObject field = new JSONObject();
	    field.put("id", id);
	    field.put("inputRequired", false);
	    field.put("type", type);
	    field.put("minimum", 0);
	    field.put("maximum", 0);
	    field.put("description", description);
	    field.put("controlType", "textbox");
	    field.put("fieldType", "default");
	    field.put("format", "none");
	    field.put("validators", new JSONArray());
	    field.put("fieldCategory", "none");
	    field.put("alignmentGroup", "");
	    field.put("contactType", "");
	    field.put("group", "");
	    field.put("required", required);
	    field.put("bioAttributes", new JSONArray());
	    field.put("requiredOn", new JSONArray());
	    field.put("subType", id);
	    return field;
	}

	public static Hashtable<Double,Properties>  getPreregIDSchemaLatestVersion(String contextKey) {

		Hashtable<Double,Properties> tbl = new Hashtable<Double,Properties> ();


		String url = VariableManager.getVariableValue(contextKey,"urlBase").toString() +
				VariableManager.getVariableValue(
				VariableManager.NS_DEFAULT,

				"uiSpec"
				).toString();

		String run_context = VariableManager.getVariableValue(contextKey,"urlBase").toString() + RUN_CONTEXT;
		String cacheKey = url + "#preregSchemaParsed";

		Object o = MosipDataSetup.getCache(cacheKey, run_context);
		if (o instanceof Hashtable) {
			return (Hashtable<Double, Properties>) o;
		}

        try {
			JSONObject resp = RestClient.get(url, genQueryParams(), new JSONObject(),contextKey);

				JSONArray identityArray = resp.getJSONObject("jsonSpec").getJSONObject("identity").getJSONArray("identity");
				JSONArray locationHierarchyArray =resp.getJSONObject("jsonSpec").getJSONObject("identity").getJSONArray("locationHierarchy");

				if(identityArray != null && locationHierarchyArray != null) {

				ObjectMapper objectMapper = new ObjectMapper();
				objectMapper.setSerializationInclusion(Include.NON_NULL);

				List<MosipIDSchema>  identityArraylistSchema  = new ArrayList<MosipIDSchema>();
				for(int i=0; i < identityArray.length(); i++) {

					 MosipIDSchema schema = objectMapper.readValue(identityArray.get(i).toString(),
							 MosipIDSchema.class);
					 identityArraylistSchema.add(schema);
				}

				JSONArray array = new JSONArray();
				for(int i=0;i<locationHierarchyArray.length();i++) {
					if (locationHierarchyArray.get(i) instanceof JSONArray) {
						array.put(locationHierarchyArray.get(i));
					} 
				}
				if(array.length()==0) {
					array.put(locationHierarchyArray);
				}

				Properties prop = new Properties();
				prop.put("locaitonherirachy", array);
				prop.put("schemaList", identityArraylistSchema);

				tbl.put(resp.getDouble("idSchemaVersion"), prop);

				MosipDataSetup.setCache(cacheKey, tbl, run_context);
			}

		} catch (Exception e) {
			logger.error(e.getMessage());
		}
        return tbl;
	}
	public static List<MosipDocCategoryModel> getDocumentCategories(String contextKey) {
	List<MosipDocCategoryModel> docCatList = null;

		String url = VariableManager.getVariableValue(contextKey,"urlBase").toString() +
				VariableManager.getVariableValue(VariableManager.NS_DEFAULT, "documentCategories").toString()+"/"
				+ VariableManager.getVariableValue(contextKey, "langCode").toString();
		String run_context = VariableManager.getVariableValue(contextKey,"urlBase").toString() + RUN_CONTEXT;
		Object o = MosipDataSetup.getCache(url,run_context);
		if(o != null)
			return( (List<MosipDocCategoryModel>) o);

		try {
			JSONObject resp = RestClient.get(url,new JSONObject() , new JSONObject(),contextKey);
			JSONArray docCatArray = resp.getJSONArray("documentcategories");

			if(docCatArray != null) {
				ObjectMapper objectMapper = new ObjectMapper();
				docCatList = objectMapper.readValue(docCatArray.toString(), 
					objectMapper.getTypeFactory().constructCollectionType(List.class, MosipDocCategoryModel.class));

				List<MosipDocCategoryModel> newDocTypeList = new ArrayList<MosipDocCategoryModel>();
				for(MosipDocCategoryModel m: docCatList) {
					if(m.getIsActive() )
						newDocTypeList.add(m);
				}
				MosipDataSetup.setCache(url, newDocTypeList,run_context);
				return newDocTypeList;

			}
		} catch (Exception e) {
			logger.error(e.getMessage());
		}
		return docCatList;
	}

	public static List<MosipDocTypeModel> getDocumentTypes(String categoryCode,String langCode,String contextKey) {

		List<MosipDocTypeModel> docTypeList = null;

		String url = VariableManager.getVariableValue(contextKey,"urlBase").toString() +
				VariableManager.getVariableValue(VariableManager.NS_DEFAULT,"documentTypes").toString();
		url = url + categoryCode +"/"+ langCode;
		String run_context = VariableManager.getVariableValue(contextKey,"urlBase").toString() + RUN_CONTEXT;
		Object o = MosipDataSetup.getCache(url,run_context);
		if(o != null)
			return( (List<MosipDocTypeModel>) o);

		try {
			JSONObject resp = RestClient.get(url,new JSONObject() , new JSONObject(),contextKey);
			JSONArray docCatArray = resp.getJSONArray("documents");

			if(docCatArray != null) {
				ObjectMapper objectMapper = new ObjectMapper();
				docTypeList = objectMapper.readValue(docCatArray.toString(), 
					objectMapper.getTypeFactory().constructCollectionType(List.class, MosipDocTypeModel.class));

				List<MosipDocTypeModel> newDocTypeList = new ArrayList<MosipDocTypeModel>();
				for(MosipDocTypeModel m: docTypeList) {
					if(m.getIsActive() )
						newDocTypeList.add(m);
				}
				MosipDataSetup.setCache(url, newDocTypeList,run_context);
				return newDocTypeList;
			}
		} catch (Exception e) {
			logger.error(e.getMessage());
		}
		return docTypeList;
	}
	public static List<MosipDocTypeModel> getMappedDocumentTypes(String categoryCode,String langCode, String contextKey) {

		List<MosipDocTypeModel> docTypeList = null;

		String url = VariableManager.getVariableValue(contextKey,"urlBase").toString() +
				VariableManager.getVariableValue(VariableManager.NS_DEFAULT,"documentTypes").toString();
		url = url + categoryCode +"/"+ langCode;
		String run_context = VariableManager.getVariableValue(contextKey,"urlBase").toString() + RUN_CONTEXT;
		Object o = MosipDataSetup.getCache(url,run_context);
		if(o != null)
			return( (List<MosipDocTypeModel>) o);

		try {
			JSONArray docCatArray = RestClient.getDoc(url,new JSONObject() , new JSONObject(),contextKey);

			if(docCatArray != null) {
				ObjectMapper objectMapper = new ObjectMapper();
				docTypeList = objectMapper.readValue(docCatArray.toString(), 
					objectMapper.getTypeFactory().constructCollectionType(List.class, MosipDocTypeModel.class));

				List<MosipDocTypeModel> newDocTypeList = new ArrayList<MosipDocTypeModel>();
				for(MosipDocTypeModel m: docTypeList) {
					if(m.getIsActive() )
						newDocTypeList.add(m);
				}
				MosipDataSetup.setCache(url, newDocTypeList,run_context);
				return newDocTypeList;
			}
		} catch (Exception e) {
			logger.error(e.getMessage());
		}
		return docTypeList;
	}


	public static Hashtable<String, List<MosipIndividualTypeModel>> getIndividualTypesFromDynamicFields(String contextKey) {
		Hashtable<String, List<MosipIndividualTypeModel>> tbl = new Hashtable<String, List<MosipIndividualTypeModel>>();
		Hashtable<String, List<DynamicFieldModel>> tblDyn = MosipMasterData.getAllDynamicFields(contextKey);
		Iterator<String> it = tblDyn.keys().asIterator();
		while(it.hasNext()) {
			String key = it.next();
			List<DynamicFieldModel> dynaFields = tblDyn.get(key);
			for(DynamicFieldModel dfm: dynaFields) {
				if(dfm.getIsActive() && dfm.getName().equals(DataProviderConstants.INDIVIDUAL_TYPE)) {
					for(DynamicFieldValueModel dfmv: dfm.getFieldVal()) {
						MosipIndividualTypeModel im = new MosipIndividualTypeModel();
						im.setCode(dfmv.getCode());
						im.setIsActive(true);
						im.setLangCode(key);

						im.setName(dfmv.getValue());

						List<MosipIndividualTypeModel> indList = tbl.get(key);
						if(indList == null) {
							indList = new ArrayList<MosipIndividualTypeModel>();

							tbl.put(key, indList);
						}
						indList.add(im);
					}

				}
			}
		}
		return tbl;
	}
	public static Hashtable<String, List<MosipIndividualTypeModel>> getIndividualTypes(String contextKey) {

		String mosipVersion = "legacy";
		if(mosipVersion.equals("1.2")) {
			return getIndividualTypesFromDynamicFields(contextKey);
		}
		return getIndividualTypes_legacy(contextKey);
	}

	public static Hashtable<String, List<MosipIndividualTypeModel>> getIndividualTypes_legacy(String contextKey) {

	    Hashtable<String, List<MosipIndividualTypeModel>> tbl = new Hashtable<>();

	    String url = VariableManager.getVariableValue(contextKey, "urlBase").toString()
	            + VariableManager.getVariableValue(VariableManager.NS_DEFAULT, "individualtypes").toString();
	    String run_context = VariableManager.getVariableValue(contextKey, "urlBase").toString() + RUN_CONTEXT;

	    Object o = MosipDataSetup.getCache(url, run_context);
	    if (o != null)
	        return (Hashtable<String, List<MosipIndividualTypeModel>>) o;

	    try {
	        JSONObject resp = RestClient.get(url, new JSONObject(), new JSONObject(), contextKey);


	        JSONArray responseArray = resp.getJSONArray("response");

	        if (responseArray != null) {
	            for (int i = 0; i < responseArray.length(); i++) {
	                JSONObject langObj = responseArray.getJSONObject(i);

	                boolean isActive = langObj.optBoolean("isActive", false);
	                if (!isActive) {
	                    continue;
	                }

	                String langCode = langObj.getString("langCode");
	                JSONArray fieldVals = langObj.getJSONArray("fieldVal");

	                List<MosipIndividualTypeModel> newList = tbl.get(langCode);
	                if (newList == null) {
	                    newList = new ArrayList<>();
	                    tbl.put(langCode, newList);
	                }

	                for (int j = 0; j < fieldVals.length(); j++) {
	                    JSONObject fieldObj = fieldVals.getJSONObject(j);

	                    MosipIndividualTypeModel model = new MosipIndividualTypeModel();
	                    model.setCode(fieldObj.getString("code"));
	                    model.setName(fieldObj.getString("value"));
	                    model.setLangCode(langCode);
	                    model.setIsActive(isActive);

	                    newList.add(model);
	                }
	            }
	            MosipDataSetup.setCache(url, tbl, run_context);
	        }
	    } catch (Exception e) {
	        logger.error(e.getMessage());
	    }
	    return tbl;
	}

	public static List<MosipGenderModel> getGenderTypes(String lang,String contextKey) {
		List<MosipGenderModel> genderTypeList = Collections.emptyList();

		String mosipVersion = "legacy";
		if(mosipVersion.equals("1.2")) {
			genderTypeList = getGenderTypesLTS(lang,contextKey);
		}else {
			String url = VariableManager.getVariableValue(contextKey,"urlBase").toString() +
					VariableManager.getVariableValue(VariableManager.NS_DEFAULT,"gendertypes").toString();
			String run_context = VariableManager.getVariableValue(contextKey,"urlBase").toString() + RUN_CONTEXT;			
							Object o = MosipDataSetup.getCache(url,run_context);
							if(o != null)
								return( (List<MosipGenderModel>) o);

							try {
								JSONObject resp = RestClient.get(url,new JSONObject() , new JSONObject(),contextKey);
								JSONArray docCatArray = resp.getJSONArray("genderType");

								if(docCatArray != null) {
									ObjectMapper objectMapper = new ObjectMapper();
									genderTypeList = objectMapper.readValue(docCatArray.toString(), 
										objectMapper.getTypeFactory().constructCollectionType(List.class, MosipGenderModel.class));

									MosipDataSetup.setCache(url, genderTypeList,run_context);
									return genderTypeList;

								}
							} catch (Exception e) {
								logger.error(e.getMessage());
							}
							return genderTypeList;
		}
		return genderTypeList;


	}
	private static List<MosipGenderModel> getGenderTypesLTS(String lang, String contextKey) {
		List<MosipGenderModel> genderTypeList = new ArrayList<>();

		String url = VariableManager.getVariableValue(contextKey,"urlBase").toString() +
				VariableManager.getVariableValue(VariableManager.NS_DEFAULT,"genderTypesByDynamicField").toString();
		String run_context = VariableManager.getVariableValue(contextKey,"urlBase").toString() + RUN_CONTEXT;
		Object o = MosipDataSetup.getCache(url +"_"+lang,run_context);
		if(o != null)
			return( (List<MosipGenderModel>) o);

		JSONArray filters= new JSONArray();
		JSONObject jsonFilters= new JSONObject();
		jsonFilters.put("columnName", "name");
		jsonFilters.put("type", "contains");
		jsonFilters.put("value", "gender");
		filters.put(jsonFilters);
		JSONArray sort= new JSONArray();
		JSONObject jsonSort= new JSONObject();
		jsonSort.put("sortType", "desc");
		jsonSort.put("sortField", "createdDateTime");
		sort.put(jsonSort);
		JSONObject jsonDynamicField = new JSONObject();
		jsonDynamicField.put("filters", filters);
		jsonDynamicField.put("sort", sort);
		jsonDynamicField.put("languageCode", lang);

		JSONObject jsonReqWrapper = new JSONObject();
		jsonReqWrapper.put("request", jsonDynamicField);
		jsonReqWrapper.put("requesttime", CommonUtil.getUTCDateTime(null));
		jsonReqWrapper.put("version", "1.0");
		jsonReqWrapper.put("id", JSONObject.NULL);
		jsonReqWrapper.put("metadata", JSONObject.NULL);
		try {
			JSONObject resp = RestClient.post(url,jsonReqWrapper,contextKey);
			if(resp!=null) {
				JSONArray genderArray =resp.getJSONArray("data");
				for (int i=0; i<genderArray.length(); i++) {
				    JSONObject genderDataItem = genderArray.getJSONObject(i);
				    String genderName = genderDataItem.getString("name");
				    String langCode = genderDataItem.getString("langCode");
				    Boolean isActive = genderDataItem.getBoolean("isActive");
				    JSONObject fieldValItem =genderDataItem.getJSONObject("fieldVal");
				    String code = fieldValItem.getString("code");
				    String value =fieldValItem.getString("value");
				    MosipGenderModel mgm= new MosipGenderModel();
				    mgm.setGenderName(genderName);
				    mgm.setCode(code);
				    mgm.setIsActive(isActive);
				    mgm.setLangCode(langCode);
				    mgm.setValue(value);
				    genderTypeList.add(mgm);
				}
				MosipDataSetup.setCache(url +"_"+lang, genderTypeList,run_context);
				return genderTypeList;
			}
		} catch (Exception e) {
			logger.error(e.getMessage());
		}
		return genderTypeList;

	}
	public static Boolean isExists(List<MosipIDSchema> lst, String val) {
		for(MosipIDSchema s: lst) {
			if(s.getSubType() != null && s.getSubType().equalsIgnoreCase(val))

				return true;
		}
		return false;
	}
	public static ApplicationConfigIdSchema getPreregLocHierarchy(String primLang, int count, String contextKey) throws Exception {

		String run_context = MosipDataSetup.getRunContextNamespace(contextKey);
		String cacheKey = "preregLocHierarchy_" + primLang + "_" + count;
		Object cached = MosipDataSetup.getCache(cacheKey, run_context);
		if (cached != null) {
			return (ApplicationConfigIdSchema) cached;
		}

		MosipPreRegLoginConfig logincConfig = getPreregLoginConfig(contextKey);
		String countryCode = logincConfig.getMosip_country_code();
		String langCode = logincConfig.getMosip_primary_language();

		if(primLang != null )
			langCode = primLang;

		LocationHierarchyModel[]  locHiModels = MosipMasterData.getLocationHierarchy(langCode,contextKey);

		if(countryCode == null || countryCode.equals("")) {
			throw new Exception("Missing pre-reg-country-code");

		}
		ApplicationConfigIdSchema idschema =  new ApplicationConfigIdSchema();

		Hashtable<Double,Properties> tblSchema = requireIDSchemaLatestVersion(contextKey);
		List<MosipIDSchema> idSchemaList = (List<MosipIDSchema>) tblSchema.get( tblSchema.keys().nextElement()).get("schemaList");
		List<MosipIDSchema> locSchemaList = new ArrayList<MosipIDSchema>();
		for(MosipIDSchema s: idSchemaList) {
			if(s.getRequired() && s.getControlType() != null && s.getControlType().equals("dropdown") &&
					(
							(s.getContactType() != null && s.getContactType().equals("Postal")) ||
							(s.getGroup() != null && (
									s.getGroup().equals("Location") ||
									s.getGroup().equals("Adresse")))
					)
			) {
				locSchemaList.add(s);
			}
		}
		idschema.setLocationHierarchy(locSchemaList);

		String levelCode = countryCode;
		String levelName = "";
		int idx = 0;

		List<Hashtable<String, MosipLocationModel>>  tblList = new ArrayList< Hashtable<String, MosipLocationModel>>();
		List<MosipLocationModel> rootLocs =  getImmedeateChildren(levelCode, langCode, contextKey);
		if(rootLocs == null || rootLocs.isEmpty()) {
			return null;
		}
		int [] idxArray = CommonUtil.generateRandomNumbers(count, rootLocs.size()-1, 0);

		for(int i=0; i < count; i++) {
			Hashtable<String, MosipLocationModel> tbl = new Hashtable<String, MosipLocationModel>();
			tblList.add(i, tbl);
			idx = idxArray[i];

			MosipLocationModel lc = rootLocs.get(idx);
			levelName = lc.getHierarchyName();

			tbl.put(levelName, lc);

			getChildLocations( locSchemaList, langCode,lc.getCode() , levelName, tbl,locHiModels,contextKey);
		}

		idschema.setTblLocations(tblList);

		MosipDataSetup.setCache(cacheKey, idschema, run_context);
		return idschema;
	}
	static void getChildLocations(List<MosipIDSchema> locHirachyList, String langCode, String levelCode,
			String levelName, Hashtable<String, MosipLocationModel> tbl, LocationHierarchyModel[]  locHiModels,String contextKey) {

		int idx=0;
		Stack<List<MosipLocationModel>> stk = new Stack<List<MosipLocationModel>>();

		while( true ) {

			List<MosipLocationModel> rootLocs =  getImmedeateChildren(levelCode, langCode, contextKey);
			if(rootLocs == null) {
				rootLocs = stk.pop();
				idx++;
			}
			if(rootLocs != null && !rootLocs.isEmpty()) {
				if(idx >= rootLocs.size())
					break;
				MosipLocationModel lc = rootLocs.get(idx );
				stk.push(rootLocs)	;
				tbl.put(lc.getHierarchyName(), lc);

				levelCode = lc.getCode();


			}
			else
				break;
		}


	}

	public static String getIDschemaStringLatest(String contextKey){
		try {
			JSONObject resp = fetchIdSchemaLatestResponse(contextKey);
			if (resp != null) {
				return resp.toString();
			}
		} catch (Exception e) {
			logger.error(e.getMessage());
		}
		return "{\"Failed\"}";

	}

	public static String postSchema(String id, int version,  JSONArray schema,String contextKey){

		String url = VariableManager.getVariableValue(contextKey,"urlBase").toString() +
		VariableManager.getVariableValue(VariableManager.NS_DEFAULT,"idschema").toString();


		JSONObject request = new JSONObject();
		request.put("description", "new ID schema post");
		request.put("effectiveFrom", CommonUtil.getUTCDateTime(LocalDateTime.now()));
		request.put("schema", schema);
		request.put("schemaVersion", version);
		request.put("title", "test");


		JSONObject obj = new JSONObject();
		obj.put("id", id);
		obj.put("metadata", new JSONObject());
		obj.put("request", request);
		obj.put("requesttime", CommonUtil.getUTCDateTime(LocalDateTime.now()));
		obj.put("version", "1.0");


		JSONObject resp;
		try{
			resp = RestClient.post(url, obj,contextKey);
			return resp.toString();
		}
		catch(Exception e){
			logger.error(e.getMessage());
			return "{\"post failed\"}";
		}

	}

	public static boolean executeMVEL(String expression, Object json) {
		try {
			Map context = new HashMap();
			context.put("identity", json);
			VariableResolverFactory resolverFactory = new MapVariableResolverFactory(context);
			return MVEL.evalToBoolean(expression, resolverFactory);
		} catch (Throwable t) {


		}
		return false;
	}

	static Boolean validateCondn(String cndnexpr, Object inputObject) {
		return MVEL.evalToBoolean(cndnexpr,inputObject);
	}
	static void testSchemaRule(String contextKey) throws Exception {

		ResidentDataProvider residentProvider = new ResidentDataProvider();
		residentProvider.addCondition(ResidentAttribute.RA_SECONDARY_LANG, "ara")
		.addCondition(ResidentAttribute.RA_Gender, Gender.Any)
		.addCondition(ResidentAttribute.RA_Age, ResidentAttribute.RA_Adult)
		.addCondition(ResidentAttribute.RA_Finger, false);
		List<ResidentModel> lst =  residentProvider.generate(contextKey);
		Hashtable<Double, Properties>  schema = MosipMasterData.getIDSchemaLatestVersion(contextKey);
		Set<Double> schemaIds = schema.keySet();
		Double schemVersion = schema.keySet().iterator().next();

		for(ResidentModel r: lst) {

			JSONObject jsonObject = CreatePersona.createIdentity(r,null,contextKey);
			MosipIdentity identity = new MosipIdentity();
			identity.setIsChild(false);
			identity.setIsLost(false);
			identity.setIsNew(true);
			identity.setIsUpdate(false);

			identity.setUpdatableFieldGroups("");
			identity.setUpdatableFields("");
			r.setIdentity(identity);


			List<MosipIDSchema> lstSchema = (List<MosipIDSchema>) schema.get( schemVersion).get("schemaList");
			for( MosipIDSchema idschema:lstSchema ) {

				List<SchemaRule>  rule = idschema.getRequiredOn();
				if(rule != null) {
					for(SchemaRule sr: rule) {
						logger.info("rule:" + sr);
						boolean bval = validateCondn(sr.getExpr(),r);
						logger.info("rule:result=" + bval);
					}
				}
			}

		}
	}

	public static JSONArray getUiSpecId(String contextKey) {
		JSONArray array= new JSONArray();
		String url = VariableManager.getVariableValue(contextKey,"urlBase").toString().trim() +"preregistration/v1/uispec/latest?identitySchemaVersion=0&version=0";

		String run_context = VariableManager.getVariableValue(contextKey,"urlBase").toString() + RUN_CONTEXT;
		String cacheKey = url + "#uiSpecRequiredFieldIds";
		Object o = MosipDataSetup.getCache(cacheKey, run_context);
		if (o instanceof JSONArray) {
			return new JSONArray(o.toString());
		}

		try {
			JSONObject resp = RestClient.get(url,new JSONObject() , new JSONObject(),contextKey);
			if(resp != null) {
				JSONArray identityArray = resp.getJSONObject("jsonSpec").getJSONObject("identity").getJSONArray("identity");
				Iterator<Object> iterator = identityArray.iterator();
				while (iterator.hasNext()) {
					JSONObject identityJson=(JSONObject)iterator.next();
					if(identityJson.getBoolean("required") && !identityJson.getString("id").toLowerCase().contains("proof")) {
						array.put(identityJson.getString("id"));
					}
				}
				logger.info("printing Array : "+ array);


				MosipDataSetup.setCache(cacheKey, array, run_context);
			}
		} catch (Exception e) {
			logger.error(e.getMessage());
		}
		return array;
	}


	public static void main(String[] args) throws Exception {
		 String	contextKey="globalvariable";
		VariableManager.setVariableValue(contextKey,"urlBase","https://sandbox.mosip.net/");
		VariableManager.setVariableValue(contextKey,"configpath","config/*/mz/1.1.5/registration-processor-mz.properties");


		getMappedDocumentTypes("POA","eng",contextKey);

		Hashtable<Double,Properties> tbl1 = getIDSchemaLatestVersion(contextKey);
		 double schemaId = tbl1.keys().nextElement();

		 List<MosipIDSchema> lstSchema = (List<MosipIDSchema>) tbl1.get(schemaId).get("schemaList");
		 List<String> reqdFields = (List<String>) tbl1.get(schemaId).get("requiredAttributes");


		List<MosipGenderModel> allg = MosipMasterData.getGenderTypes("eng",contextKey);
		allg.forEach( g-> {
			logger.info(g.getCode() +"\t" + g.getGenderName());
		});
		testSchemaRule(contextKey);
		System.exit(1);
		ApplicationConfigIdSchema ss;
		try {
			ss = getPreregLocHierarchy("fra",1,contextKey);
			logger.info(ss.toJSONString());

		} catch (Exception e) {
			logger.error(e.getMessage());
		}
		System.exit(0);


		if(0 ==1) {

		HashMap<String,LocationHierarchyModel[]> locHi = getAllLocationHierarchies(contextKey);

		List<MosipGenderModel> genderTypes = MosipMasterData.getGenderTypes("hin",contextKey);

		List<MosipBiometricTypeModel> bioTypes = getBiometricTypes(contextKey);
		for(MosipBiometricTypeModel bt: bioTypes) {

			logger.info(bt.toJSONString());
			List<MosipBiometricAttributeModel> bioAttrs = getBiometricAttrByTypes(bt.getCode(), bt.getLangCode(),contextKey);
			for(MosipBiometricAttributeModel bam: bioAttrs) {
				logger.info(bam.toJSONString());
			}

		}
			Hashtable<String, List<MosipIndividualTypeModel>>indTypes =  getIndividualTypes(contextKey);
			List<MosipDocCategoryModel> docCat =getDocumentCategories(contextKey);

			 List<MosipDocTypeModel> dcoTypes= getDocumentTypes(docCat.get(0).getCode(),docCat.get(0).getLangCode(),contextKey);


			Hashtable<String,List<DynamicFieldModel>> lstDynF =  getAllDynamicFields(contextKey) ;
			lstDynF.forEach( (k,v)->{

				for(DynamicFieldModel dm: v) {

					logger.info(dm.getName() );


				}

			});

			Hashtable<Double,Properties> tbl = getIDSchemaLatestVersion(contextKey);
			List<MosipIDSchema> lst = null;
			if(tbl != null)
				lst = (List<MosipIDSchema>) tbl.get( tbl.keys().nextElement()).get("schemaList");
			lst.forEach( (sch)->{
				logger.info(sch.getId() + " " + sch.getRequired());
			});
			List<MosipLanguage> langs =  getConfiguredLanguages(contextKey);


			langs.forEach( (l) ->{
				logger.info(l.getCode() + " "+ l.getName());


			});


			Set<String> langSet = locHi.keySet();
			langSet.forEach( (langcode) ->{
				LocationHierarchyModel[] locHierachies = locHi.get(langcode);
				for(int i=0; i < locHierachies.length; i++) {
					List<MosipLocationModel> list = getLocationsByLevel(locHierachies[i].getHierarchyLevelName(), contextKey);
					list.forEach((m) ->{
						logger.info(m.getCode());
					});
				}	
			});

		}
	}

	/**
	 * Pre-loads {@code validdocuments/{category}/{lang}} into run cache.
	 */
	public static int warmValidDocumentsCache(String contextKey, List<String> langCodes) {
		int warmed = 0;
		for (String langCode : langCodes) {
			for (String category : STANDARD_DOC_CATEGORIES) {
				try {
					List<MosipDocTypeModel> docs = getMappedDocumentTypes(category, langCode, contextKey);
					if (docs != null) {
						warmed++;
					}
				} catch (Exception e) {
					logger.debug("warmValidDocumentsCache {}/{} failed: {}", category, langCode, e.getMessage());
				}
			}
		}
		return warmed;
	}

}
