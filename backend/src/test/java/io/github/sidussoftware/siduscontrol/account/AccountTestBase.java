package io.github.sidussoftware.siduscontrol.account;

import static java.nio.charset.StandardCharsets.US_ASCII;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import io.github.sidussoftware.siduscontrol.IntegrationTest;
import jakarta.servlet.http.Cookie;
import java.time.Duration;
import java.util.regex.Pattern;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/** Goes through first access and login as the owner does, setup code from the logs included. */
@ExtendWith(OutputCaptureExtension.class)
abstract class AccountTestBase extends IntegrationTest {

  static final String PASSWORD = "correct horse battery";

  private static final Pattern SETUP_CODE = Pattern.compile("setup code: ([0-9a-f]{32})\\b");
  private static int addresses;

  @Autowired JdbcClient db;
  @Autowired private SetupCode setupCode;

  /** The secret of the current account, as the authenticator app has it. */
  String secret;

  @BeforeEach
  void removeAccount() {
    // The commands of the guide for a lost phone or password.
    db.sql("DELETE FROM accounts").update();
    db.sql("DELETE FROM spring_session").update();
    db.sql("DELETE FROM activities").update();
  }

  /** What the panel does at startup; returns the setup code read from the log. */
  String restart(CapturedOutput output) {
    int before = output.length();
    setupCode.announce();
    var line = SETUP_CODE.matcher(output.toString().substring(before));
    return line.find() ? line.group(1) : null;
  }

  /** Every call is a new client, so that no test uses up the attempts of another. */
  static synchronized String newAddress() {
    addresses++;
    return "10.0." + addresses / 256 + "." + addresses % 256;
  }

  static MockHttpServletRequestBuilder json(
      MockHttpServletRequestBuilder request, String address, String body) {
    return request
        .contentType(MediaType.APPLICATION_JSON)
        .content(body)
        .with(csrfToken())
        .with(r -> {
          r.setRemoteAddr(address);
          return r;
        });
  }

  ResultActions startSetup(String code, String address) throws Exception {
    return mvc.perform(
        json(post("/api/v1/auth/setup/start"), address, "{\"setupCode\":\"" + code + "\"}"));
  }

  ResultActions finishSetup(String setupCode, String password, String code, String address)
      throws Exception {
    var body =
        """
        {"setupCode":"%s","username":"ana","password":"%s","secret":"%s","code":"%s","language":"it"}
        """;
    return mvc.perform(
        json(
            post("/api/v1/auth/setup"),
            address,
            body.formatted(setupCode, password, secret, code)));
  }

  /** Completes first access and returns the session cookie. */
  Cookie createAccount(CapturedOutput output) throws Exception {
    String code = restart(output);
    var started = startSetup(code, newAddress()).andReturn().getResponse().getContentAsString();
    secret = JsonPath.read(started, "$.secret");
    return finishSetup(code, PASSWORD, freshCode(), newAddress())
        .andExpect(status().isNoContent())
        .andReturn()
        .getResponse()
        .getCookie("SESSION");
  }

  /** The first page of the login: username and password, without the code. */
  ResultActions startLogin(String username, String password, String address) throws Exception {
    var body = "{\"username\":\"%s\",\"password\":\"%s\"}";
    return mvc.perform(
        json(post("/api/v1/auth/login/start"), address, body.formatted(username, password)));
  }

  ResultActions login(String username, String password, String code, String address)
      throws Exception {
    var body = "{\"username\":\"%s\",\"password\":\"%s\",\"code\":\"%s\"}";
    return mvc.perform(
        json(post("/api/v1/auth/login"), address, body.formatted(username, password, code)));
  }

  Cookie login() throws Exception {
    return login("ana", PASSWORD, freshCode(), newAddress())
        .andExpect(status().isNoContent())
        .andReturn()
        .getResponse()
        .getCookie("SESSION");
  }

  /** Waits for the next code of the authenticator app, one that has never been used. */
  String freshCode() {
    clock.advance(Duration.ofSeconds(30));
    return codeOfStep(clock.instant().getEpochSecond() / 30);
  }

  /** A code that expired long ago. */
  String wrongCode() {
    return codeOfStep(clock.instant().getEpochSecond() / 30 - 1000);
  }

  private String codeOfStep(long step) {
    return new String(Totp.code(Totp.fromBase32(secret), step), US_ASCII);
  }
}
