package io.mosip.testrig.dslrig.ivv.e2e.methods;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

import org.json.JSONObject;

import io.mosip.testrig.dslrig.ivv.core.base.StepInterface;
import io.mosip.testrig.dslrig.ivv.core.exceptions.RigInternalError;
import io.mosip.testrig.dslrig.ivv.orchestrator.BaseTestCaseUtil;

/**
 * Sets a one-shot packet-creator variable for the current context.
 * CRVS death reads {@code crvsDeclaredAsDeceased} and {@code crvsDeceasedDeclarationDate}
 * and removes them after the packet is built.
 */
public class SetPacketField extends BaseTestCaseUtil implements StepInterface {

	private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(20)).build();

	@Override
	public void run() throws RigInternalError {
		if (step.getParameters() == null || step.getParameters().size() < 2) {
			this.hasError = true;
			throw new RigInternalError("set packet field needs a field name and a field value");
		}
		String name = step.getParameters().get(0);
		String value = step.getParameters().get(1);
		if (name == null || name.isBlank() || value == null || value.isBlank()) {
			this.hasError = true;
			throw new RigInternalError("set packet field name and value must both be set");
		}
		String contextKey = step.getScenario().getCurrentStep().get("contextKey");
		if (contextKey == null || contextKey.isBlank()) {
			this.hasError = true;
			throw new RigInternalError("set packet field requires a context from set context");
		}
		try {
			String url = baseUrl + "/context/server/" + contextKey;
			HttpResponse<String> current = HTTP.send(
					HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(30)).GET().build(),
					HttpResponse.BodyHandlers.ofString());
			if (current.statusCode() != 200) {
				this.hasError = true;
				throw new RigInternalError("Could not read packet creator context: HTTP " + current.statusCode());
			}
			JSONObject props = new JSONObject(current.body());
			props.put(name.trim(), value.trim());
			HttpResponse<String> updated = HTTP.send(HttpRequest.newBuilder(URI.create(url))
					.timeout(Duration.ofSeconds(60))
					.header("Content-Type", "application/json")
					.POST(HttpRequest.BodyPublishers.ofString(props.toString()))
					.build(), HttpResponse.BodyHandlers.ofString());
			if (updated.statusCode() != 200) {
				this.hasError = true;
				throw new RigInternalError("Could not update packet creator context: HTTP " + updated.statusCode()
						+ " " + updated.body());
			}
		} catch (RigInternalError e) {
			throw e;
		} catch (Exception e) {
			this.hasError = true;
			throw new RigInternalError("set packet field failed: " + e.getMessage());
		}
	}
}
