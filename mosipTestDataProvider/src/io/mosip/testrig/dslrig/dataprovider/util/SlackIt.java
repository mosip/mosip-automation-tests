package io.mosip.testrig.dslrig.dataprovider.util;
import java.io.IOException;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.slack.api.Slack;
import com.slack.api.methods.MethodsClient;
import com.slack.api.methods.SlackApiException;
import com.slack.api.methods.request.chat.ChatPostMessageRequest;
import com.slack.api.methods.response.chat.ChatPostMessageResponse;

public class SlackIt {
	private static final Logger logger = LoggerFactory.getLogger(SlackIt.class);
	static Slack slack = Slack.getInstance();


	static String defaultChannel = "﻿#automation-integration";

	static String getToken() {
		String token = System.getProperty("slack.bot.token");
		if (token == null || token.isBlank())
			token = System.getenv("SLACK_BOT_TOKEN");
		return token;
	}
	public static Boolean postMessage(String channelName, String message) {

		String token = getToken();
		if (token == null || token.isBlank()) {
			logger.warn("Slack token not configured (slack.bot.token / SLACK_BOT_TOKEN); skipping Slack message");
			return false;
		}
		if(channelName == null)
			channelName = defaultChannel;
		MethodsClient methods = slack.methods(token);

	    ChatPostMessageRequest request = ChatPostMessageRequest.builder()
	   .channel(channelName) 
	   .text(message)
	   .build();


	    try {
			ChatPostMessageResponse response = methods.chatPostMessage(request);
			if(response.isOk())
				return true;

	    } catch (IOException | SlackApiException e) {
	    	logger.error(e.getMessage());
		}
	    return false;
	}
	public static void main(String[] argv) {
		postMessage("#automation-integration", "test message");
	}

}
