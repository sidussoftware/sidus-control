package io.github.sidussoftware.siduscontrol.account;

import static java.nio.charset.StandardCharsets.UTF_16;
import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.Socket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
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
    var body = HttpRequest.BodyPublishers.ofString(body(password));
    return login(forwardedFor, "application/json", body);
  }

  private String body(String password) {
    return "{\"username\":\"ana\",\"password\":\"%s\",\"code\":\"%s\"}"
        .formatted(password, freshCode());
  }

  private HttpResponse<String> login(
      String forwardedFor, String contentType, HttpRequest.BodyPublisher body)
      throws IOException, InterruptedException {
    var request =
        HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/v1/auth/login"))
            .version(HttpClient.Version.HTTP_1_1)
            .header("Content-Type", contentType)
            .header("Cookie", "XSRF-TOKEN=token")
            .header("X-XSRF-TOKEN", "token")
            .header("X-Forwarded-For", forwardedFor)
            .POST(body)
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

  // The build puts a hash into the names of these files: a new version has other names.
  @Test
  void theFilesOfThePagesAreCompressedAndKeptByTheBrowser() throws Exception {
    Path assets = Files.createDirectories(Path.of("target/test-classes/static/assets"));
    Files.writeString(assets.resolve("test.js"), "// a script\n".repeat(1000));

    var script = getCompressed("/assets/test.js");
    assertThat(script.statusCode()).isEqualTo(200);
    assertThat(script.headers().firstValue("Content-Encoding")).hasValue("gzip");
    assertThat(script.headers().firstValue("Cache-Control"))
        .hasValue("max-age=31536000, public, immutable");

    for (String path : List.of("/assets/missing.js", "/actuator/health", "/api/v1/servers")) {
      var response = getCompressed(path);
      assertThat(response.headers().firstValue("Content-Encoding")).as(path).isEmpty();
      assertThat(response.headers().firstValue("Cache-Control").orElse(""))
          .as(path)
          .contains("no-store");
    }
  }

  private HttpResponse<Void> getCompressed(String path) throws IOException, InterruptedException {
    var request =
        HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
            .header("Accept-Encoding", "gzip")
            .build();
    try (var client = HttpClient.newHttpClient()) {
      return client.send(request, HttpResponse.BodyHandlers.discarding());
    }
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

  // Whoever is on the internet can send one: without a limit a few of them fill the memory.
  @ParameterizedTest
  @CsvSource({
    "application/json, false, 400, BAD_REQUEST",
    "application/json, true, 400, BAD_REQUEST",
    "application/json;charset=UTF-16, true, 400, BAD_REQUEST",
    "application/yaml, false, 415, UNSUPPORTED_MEDIA_TYPE",
  })
  void aHugeBodyIsRefused(
      String type, boolean chunked, int status, String code, CapturedOutput output)
      throws Exception {
    createAccount(output);
    String body = body(PASSWORD).replace("{", "{\"more\":\"" + "x".repeat(65536) + "\",");
    byte[] huge = body.getBytes(type.endsWith("UTF-16") ? UTF_16 : UTF_8);
    int before = output.length();

    var response =
        login(
            newAddress(),
            type,
            chunked
                ? HttpRequest.BodyPublishers.ofInputStream(() -> new ByteArrayInputStream(huge))
                : HttpRequest.BodyPublishers.ofByteArray(huge));

    assertThat(response.statusCode()).isEqualTo(status);
    assertThat(response.headers().firstValue("Content-Type")).hasValue("application/problem+json");
    assertThat(response.body()).contains("\"code\":\"" + code + "\"").doesNotContain("65536");
    assertThat(output.toString().substring(before)).doesNotContain("WARN", "ERROR");
  }

  // Tomcat reads forms by itself when somebody asks for a parameter: Spring Security does, on every
  // path, if the CSRF header is missing.
  @ParameterizedTest
  @CsvSource({
    "application/x-www-form-urlencoded, /api/v1/auth/login, true, 415, UNSUPPORTED_MEDIA_TYPE",
    "application/x-www-form-urlencoded, /, false, 403, FORBIDDEN",
    "multipart/form-data;boundary=x, /api/v1/auth/login, true, 415, UNSUPPORTED_MEDIA_TYPE",
    "multipart/form-data;boundary=x, /api/v1/auth/login, false, 403, FORBIDDEN",
    "multipart/form-data;boundary=x, /actuator/health, true, 405, METHOD_NOT_ALLOWED",
    "multipart/form-data;boundary=x, /actuator/health, false, 403, FORBIDDEN",
    "multipart/form-data, /api/v1/auth/login, true, 415, UNSUPPORTED_MEDIA_TYPE",
    "multipart/form-data, /, false, 403, FORBIDDEN",
  })
  void aHugeFormIsRefusedWithoutReadingIt(
      String type, String path, boolean csrfHeader, int status, String code, CapturedOutput output)
      throws Exception {
    int before = output.length();
    try (var socket = new Socket("127.0.0.1", port)) {
      socket.setSoTimeout(10_000);
      // Only the beginning of the body: whoever tries to read it all fails.
      socket
          .getOutputStream()
          .write(
              """
              POST %s HTTP/1.1
              Host: localhost
              Connection: close
              Cookie: XSRF-TOKEN=token
              %s: token
              Content-Type: %s
              Content-Length: 5000000

              --x
              Content-Disposition: form-data; name="username"

              xxxxxxxxxx\
              """
                  .formatted(path, csrfHeader ? "X-XSRF-TOKEN" : "X-Other", type)
                  .replace("\n", "\r\n")
                  .getBytes(UTF_8));
      socket.shutdownOutput();
      assertThat(new String(socket.getInputStream().readAllBytes(), UTF_8))
          .startsWith("HTTP/1.1 " + status)
          .contains("\"code\":\"" + code + "\"");
    }
    assertThat(output.toString().substring(before)).doesNotContain("ERROR");
  }
}
