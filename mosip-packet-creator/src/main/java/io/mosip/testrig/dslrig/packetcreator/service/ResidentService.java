package io.mosip.testrig.dslrig.packetcreator.service;

import java.nio.file.Path;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import io.mosip.testrig.dslrig.dataprovider.models.ResidentModel;
import io.mosip.testrig.dslrig.dataprovider.test.registrationclient.RegistrationSteps;
import io.mosip.testrig.dslrig.packetcreator.util.PersonaPathValidator;
import io.restassured.response.Response;

@Component
public class ResidentService {

	private static final Logger logger = LoggerFactory.getLogger(ResidentService.class);

	@Autowired
	private PersonaPathValidator personaPathValidator;

	public String downloadCard(String personaPath, String uin, String context) throws Exception {
		Path safePath = personaPathValidator.validatePersonaFile(personaPath, context);
		ResidentModel resident = ResidentModel.readPersona(safePath.toString());
		RegistrationSteps steps = new RegistrationSteps();
		return steps.downloadCard(resident, uin, context);
	}

	public String getRIDStatus(String rid, String context) {
		RegistrationSteps steps = new RegistrationSteps();
		try {
			return steps.getRIDStatus(rid, context);
		} catch (Exception e) {
			logger.error("getRIDStatus", e);
		}
		return "{Failed}";
	}

	public String getWorkflowStatus(String rid, String context) {
		RegistrationSteps steps = new RegistrationSteps();
		try {
			return steps.getWorkflowStatus(rid, context);
		} catch (Exception e) {
			logger.error("getWorkflowStatus", e);
		}
		return "{Failed}";
	}

	public String getUINByRID(String rid, String context) throws Exception {
		RegistrationSteps steps = new RegistrationSteps();
		return steps.getUINByRID(rid, context);

	}

	public Response getStagesByRID(String rid, String context) throws Exception {
		RegistrationSteps steps = new RegistrationSteps();
		return steps.getStagesByRID(rid, context);
	}
}
