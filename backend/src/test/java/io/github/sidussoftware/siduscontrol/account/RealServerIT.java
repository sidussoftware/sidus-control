package io.github.sidussoftware.siduscontrol.account;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.web.server.LocalServerPort;

/**
 * What MockMvc cannot show: the flags of the cookie and the address of the client come from Tomcat.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class RealServerIT extends AccountTestBase {

  @LocalServerPort private int port;

  private HttpResponse<String> login(String password, String forwardedFor)
      throws IOException, InterruptedException {
    var body = "{\"username\":\"ana\",\"password\":\"%s\",\"code\":\"%s\"}";
    var request =
        HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/v1/auth/login"))
            .header("Content-Type", "application/json")
            .header("Cookie", "XSRF-TOKEN=token")
            .header("X-XSRF-TOKEN", "token")
            .header("X-Forwarded-For", forwardedFor)
            .POST(HttpRequest.BodyPublishers.ofString(body.formatted(password, freshCode())))
            .build();
    try (var client = HttpClient.newHttpClient()) {
      return client.send(request, HttpResponse.BodyHandlers.ofString());
    }
  }

  @Test
  void theSessionCookieIsProtected(CapturedOutput output) throws Exception {
    createAccount(output);

    var response = login(PASSWORD, newAddress());

    assertThat(response.statusCode()).isEqualTo(204);
    assertThat(response.headers().allValues("Set-Cookie"))
        .singleElement()
        .asString()
        .startsWith("SESSION=")
        .contains("; Secure", "; HttpOnly", "; SameSite=Lax")
        .doesNotContain("Domain", "Max-Age");
  }

  // The test itself is the proxy, on 127.0.0.1.
  @ParameterizedTest
  @CsvSource({
    // the address the proxy added counts, not what the client wrote before it
    "'198.51.100.7, 203.0.113.9', 203.0.113.9",
    // what comes from a private network is taken for another proxy
    "'198.51.100.7, 192.168.1.20', 198.51.100.7",
    "not an address,",
  })
  void theAddressComesFromTheProxy(String forwardedFor, String recorded, CapturedOutput output)
      throws Exception {
    createAccount(output);

    assertThat(login("wrong password", forwardedFor).statusCode()).isEqualTo(401);

    var ip = "SELECT coalesce(ip, 'none') FROM activities WHERE type = 'LOGIN_FAILED'";
    assertThat(db.sql(ip).query(String.class).single())
        .isEqualTo(recorded == null ? "none" : recorded);
  }
}
