package io.github.sidussoftware.siduscontrol.server;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.startsWith;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import io.github.sidussoftware.siduscontrol.IntegrationTest;
import io.github.sidussoftware.siduscontrol.TestServer;
import io.github.sidussoftware.siduscontrol.ssh.HostKey;
import io.github.sidussoftware.siduscontrol.ssh.PanelKey;
import io.github.sidussoftware.siduscontrol.ssh.SshClient;
import io.github.sidussoftware.siduscontrol.ssh.SshException;
import io.github.sidussoftware.siduscontrol.status.DockerMode;
import io.github.sidussoftware.siduscontrol.status.Role;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import tools.jackson.databind.json.JsonMapper;

class ServerIT extends IntegrationTest {

  private static final String SERVERS = "/api/v1/servers";
  private static final String READ_ONLY = "{\"role\":\"READ_ONLY\",\"docker\":\"NONE\"}";

  @Autowired private JdbcClient db;
  @Autowired private JsonMapper json;
  @Autowired private ServerRepository servers;
  @Autowired private SshClient ssh;
  @Autowired private PanelKey panelKey;

  @BeforeEach
  void removeServers() {
    db.sql("DELETE FROM servers").update();
    db.sql("DELETE FROM activities").update();
  }

  private ResultActions send(MockHttpServletRequestBuilder request, String body) throws Exception {
    return mvc.perform(request.contentType(MediaType.APPLICATION_JSON).content(body).with(owner()));
  }

  private ResultActions add(String name, String address, int sshPort) throws Exception {
    var body =
        Map.of(
            "name",
            name,
            "address",
            address,
            "sshPort",
            sshPort,
            "role",
            "READ_ONLY",
            "docker",
            "NONE");
    return send(post(SERVERS), json.writeValueAsString(body));
  }

  private String added(String name, String address, int sshPort) throws Exception {
    return read(add(name, address, sshPort).andExpect(status().isCreated()), "$.id");
  }

  private ResultActions edit(String id, String name, String address, int sshPort) throws Exception {
    var body = Map.of("name", name, "address", address, "sshPort", sshPort);
    return send(put(SERVERS + "/" + id), json.writeValueAsString(body));
  }

  private ResultActions probe(String id) throws Exception {
    return mvc.perform(post(SERVERS + "/{id}/probe", id).with(owner()));
  }

  private ResultActions confirm(String id, String fingerprint) throws Exception {
    return send(post(SERVERS + "/" + id + "/confirm"), "{\"fingerprint\":\"" + fingerprint + "\"}");
  }

  private void expectConfirmed(String id, boolean confirmed) throws Exception {
    mvc.perform(get(SERVERS + "/{id}", id).with(owner()))
        .andExpect(jsonPath("$.status").value("PENDING"))
        .andExpect(jsonPath("$.confirmed").value(confirmed));
  }

  private static void expectFound(ResultActions probe, String fingerprint, boolean confirmed)
      throws Exception {
    probe
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.fingerprint").value(fingerprint))
        .andExpect(jsonPath("$.confirmed").value(confirmed));
  }

  private static String read(ResultActions result, String path) throws Exception {
    return JsonPath.read(result.andReturn().getResponse().getContentAsString(), path);
  }

  private static void expectError(ResultActions result, int status, String code) throws Exception {
    result.andExpect(status().is(status)).andExpect(jsonPath("$.code").value(code));
  }

  private static void expectInvalid(ResultActions result, String field) throws Exception {
    expectError(result, 400, "BAD_REQUEST");
    result.andExpect(jsonPath("$.errors[*].field").value(contains(field)));
  }

  private Map<String, Object> row(String id) {
    return db.sql("SELECT * FROM servers WHERE id = ?")
        .param(UUID.fromString(id))
        .query()
        .singleRow();
  }

  private List<String> activities() {
    return db.sql("SELECT type || ' ' || detail FROM activities ORDER BY created_at, id")
        .query(String.class)
        .list();
  }

  @Test
  void addProbeConfirmAgainstARealServer() throws Exception {
    var body =
        """
        {"name":"apps-01","address":"%s","sshPort":%d,"role":"APPS","docker":"ROOT",
         "dockerUser":null,"appsDir":"/srv/apps/"}
        """
            .formatted(TestServer.address(), TestServer.sshPort());
    var added = send(post(SERVERS), body).andExpect(status().isCreated());
    String id = read(added, "$.id");
    added.andExpect(header().string("Location", SERVERS + "/" + id));

    // The installer has not run yet, at least not with this panel's key.
    TestServer.run("rm -f /etc/sidus/.ssh/authorized_keys");
    expectError(probe(id), 502, "KEY_REJECTED");

    String printed = TestServer.install(read(added, "$.configLine"));

    expectFound(probe(id), printed, false);
    assertThat(row(id)).containsEntry("status", "PENDING").containsEntry("host_key", null);
    expectConfirmed(id, false);

    confirm(id, printed).andExpect(status().isNoContent());
    assertThat(row(id)).containsEntry("status", "PENDING").containsEntry("apps_dir", "/srv/apps");
    assertThat((String) row(id).get("host_key")).startsWith("AAAAC3NzaC1lZDI1NTE5");
    expectConfirmed(id, true); // still PENDING: this is what tells that a reading is on its way
    expectFound(probe(id), printed, true);
    assertThat(activities()).containsExactly("SERVER_ADDED apps-01", "HOST_KEY_CONFIRMED apps-01");

    aChangedKeyIsConfirmedAgain(id, printed);
  }

  /** What the collector finds is simulated here; CollectorIT has the real one. */
  private void aChangedKeyIsConfirmedAgain(String id, String oldFingerprint) throws Exception {
    Object oldKey = row(id).get("host_key");
    TestServer.changeHostKey();
    db.sql("UPDATE servers SET status = 'HOST_KEY_CHANGED'").update();

    expectError(confirm(id, oldFingerprint), 409, "FINGERPRINT_MISMATCH");
    assertThat(row(id))
        .containsEntry("status", "HOST_KEY_CHANGED")
        .containsEntry("host_key", oldKey);

    String fingerprint = read(probe(id).andExpect(status().isOk()), "$.fingerprint");
    assertThat(fingerprint).isNotEqualTo(oldFingerprint);
    expectFound(probe(id), fingerprint, false);
    confirm(id, fingerprint).andExpect(status().isNoContent());
    assertThat(row(id)).containsEntry("status", "PENDING");
    assertThat(row(id).get("host_key")).isNotEqualTo(oldKey);
  }

  @Test
  void confirmRefusesAnotherFingerprint() throws Exception {
    String id = added("web", TestServer.address(), TestServer.sshPort());

    expectError(confirm(id, "SHA256:" + "A".repeat(43)), 409, "FINGERPRINT_MISMATCH");

    assertThat(row(id)).containsEntry("host_key", null).containsEntry("status", "PENDING");
    assertThat(activities()).containsExactly("SERVER_ADDED web");
  }

  // The owner may change the address while the panel is reading the key at the old one.
  @Test
  void aKeyReadAtAnotherAddressIsNotStored() throws Exception {
    String id = added("web", "10.0.0.5", 22);
    var uuid = UUID.fromString(id);

    assertThat(servers.confirmHostKey(uuid, "10.0.0.6", 22, "key", clock.instant())).isZero();
    assertThat(servers.confirmHostKey(uuid, "10.0.0.5", 23, "key", clock.instant())).isZero();

    assertThat(row(id)).containsEntry("host_key", null);
  }

  @Test
  void theKeyIsNotConfirmedWithoutItsActivity() throws Exception {
    String id = added("web", TestServer.address(), TestServer.sshPort());
    String fingerprint = ssh.scan(TestServer.address(), TestServer.sshPort()).fingerprint();
    db.sql(
            """
            ALTER TABLE activities
              ADD CONSTRAINT ck_test CHECK (type <> 'HOST_KEY_CONFIRMED') NOT VALID
            """)
        .update();
    try {
      expectError(confirm(id, fingerprint), 500, "INTERNAL_SERVER_ERROR");
    } finally {
      db.sql("ALTER TABLE activities DROP CONSTRAINT ck_test").update();
    }
    assertThat(row(id)).containsEntry("host_key", null);
  }

  // sshd reads the list in order and refuses the key at the first entry that it does not like.
  @Test
  void theInstallerAndSshdAcceptTheAddressesOfThePanel() {
    var settings = new ServerSettings(Role.READ_ONLY, DockerMode.NONE, null, null);
    var from = List.of("192.0.2.7", "192.0.2.0/24", "2001:db8::1", "2001:db8:1::/48", "0.0.0.0/0");
    HostKey key = ssh.scan(TestServer.address(), TestServer.sshPort());

    TestServer.install(ConfigLine.of(panelKey, settings, from.subList(0, 4)));
    assertThatExceptionOfType(SshException.class)
        .isThrownBy(() -> readTestServer(key))
        .returns(SshException.Reason.KEY_REJECTED, SshException::reason);

    TestServer.install(ConfigLine.of(panelKey, settings, from));
    assertThat(readTestServer(key)).startsWith("{");
  }

  private String readTestServer(HostKey key) {
    return ssh.status(UUID.randomUUID(), TestServer.address(), TestServer.sshPort(), key);
  }

  @Test
  void anUnreachableServerIsExplained() throws Exception {
    String web = added("web", "127.0.0.1", 1);
    expectError(probe(web), 502, "UNREACHABLE");
    expectError(confirm(web, "SHA256:x"), 502, "UNREACHABLE");
    probe(web).andExpect(jsonPath("$.hint").doesNotExist());

    // The network that rootless Docker gives to its containers
    probe(added("host", "10.0.2.2", 1)).andExpect(jsonPath("$.hint").value("ROOTLESS_SUBNET"));
  }

  @ParameterizedTest
  @ValueSource(strings = {"10.0.0.5", "2001:db8::1", "web-1.example.com"})
  void goodAddressesAreAccepted(String address) throws Exception {
    assertThat(row(added("web", address, 22))).containsEntry("address", address);
  }

  @ParameterizedTest
  @ValueSource(strings = {"-oProxyCommand=x", "a b", "", "x;id"})
  void addressIsValidated(String address) throws Exception {
    expectInvalid(add("web", address, 22), "address");
    expectInvalid(edit(added("web", "10.0.0.5", 22), "web", address, 22), "address");
  }

  @ParameterizedTest
  @CsvSource({"0", "65536", "-1"})
  void portIsValidated(int port) throws Exception {
    expectInvalid(add("web", "10.0.0.5", port), "sshPort");
  }

  @ParameterizedTest
  @ValueSource(strings = {"", "  ", "a\nb", "a\u0000b", "a\u202eb"})
  void nameIsValidated(String name) throws Exception {
    expectInvalid(add(name, "10.0.0.5", 22), "name");
  }

  @Test
  void missingFieldsAreNamed() throws Exception {
    var result = send(post(SERVERS), "{\"role\":\"APPS\",\"docker\":\"ROOTLESS\"}");
    expectError(result, 400, "BAD_REQUEST");
    assertThat(
            JsonPath.<List<String>>read(
                result.andReturn().getResponse().getContentAsString(), "$.errors[*].field"))
        .containsExactlyInAnyOrder("name", "address", "sshPort", "dockerUser", "appsDir");
  }

  @Test
  void sameNameOrAddressTwiceIsRefused() throws Exception {
    added("Web", "2001:db8::1", 22);
    String other = added("other", "2001:db8::1", 2222); // another server behind the same address

    var sameName = add(" wEB ", "10.0.0.5", 22);
    expectError(sameName, 409, "NAME_TAKEN");
    sameName.andExpect(jsonPath("$.field").value("name"));
    var sameAddress = add("db", "2001:DB8:0::1", 22);
    expectError(sameAddress, 409, "ADDRESS_TAKEN");
    sameAddress.andExpect(jsonPath("$.field").value("address"));

    expectError(edit(other, "WEB", "2001:db8::1", 2222), 409, "NAME_TAKEN");
    expectError(edit(other, "other", "2001:db8::1", 22), 409, "ADDRESS_TAKEN");
    assertThat(row(other)).containsEntry("name", "other").containsEntry("ssh_port", 2222);
    assertThat(activities()).containsExactly("SERVER_ADDED Web", "SERVER_ADDED other");
  }

  @Test
  void theSameServerAddedTwiceAtOnceIsAddedOnce() throws Exception {
    Callable<Integer> add = () -> add("web", "10.0.0.5", 22).andReturn().getResponse().getStatus();
    try (var threads = Executors.newFixedThreadPool(4)) {
      var statuses =
          threads.invokeAll(List.of(add, add, add, add)).stream()
              .map(result -> result.resultNow())
              .toList();
      assertThat(statuses).containsExactlyInAnyOrder(201, 409, 409, 409);
    }
  }

  @Test
  void editKeepsTheConfirmedKeyAndTheStatus() throws Exception {
    String id = added("web", "10.0.0.5", 22);
    db.sql("UPDATE servers SET status = 'OK', host_key = 'key'").update();

    edit(id, "Web 1", "Web.Example.com.", 2222).andExpect(status().isNoContent());
    edit(id, "WEB 1", "web.example.com", 2222).andExpect(status().isNoContent()); // itself

    assertThat(row(id))
        .containsEntry("name", "WEB 1")
        .containsEntry("address", "web.example.com")
        .containsEntry("ssh_port", 2222)
        .containsEntry("host_key", "key")
        .containsEntry("status", "OK");
    assertThat(activities())
        .containsExactly("SERVER_ADDED web", "SERVER_CHANGED Web 1", "SERVER_CHANGED WEB 1");
  }

  @Test
  void aNewConfigLineChangesTheSettings() throws Exception {
    String id = added("web", "10.0.0.5", 22);
    String path = SERVERS + "/" + id + "/config-line";

    send(post(path), READ_ONLY)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.configLine").value(startsWith("sidus1 key=AAAA")));
    assertThat(activities()).containsExactly("SERVER_ADDED web"); // nothing has changed

    var rootless =
        """
        {"role":"APPS","docker":"ROOTLESS","dockerUser":"deploy","appsDir":"/srv/apps"}\
        """;
    String line = read(send(post(path), rootless).andExpect(status().isOk()), "$.configLine");

    assertThat(line).endsWith(" role=apps docker=rootless docker-user=deploy apps-dir=/srv/apps");
    assertThat(row(id))
        .containsEntry("role", "APPS")
        .containsEntry("docker", "ROOTLESS")
        .containsEntry("docker_user", "deploy")
        .containsEntry("apps_dir", "/srv/apps");
    assertThat(activities()).containsExactly("SERVER_ADDED web", "SERVER_CHANGED web");
    expectInvalid(send(post(path), rootless.replace("/srv/apps", "/etc/x")), "appsDir");
  }

  @Test
  void removeDeletesTheServer() throws Exception {
    String id = added("web", "10.0.0.5", 22);

    mvc.perform(delete(SERVERS + "/" + id).with(owner())).andExpect(status().isNoContent());

    assertThat(db.sql("SELECT count(*) FROM servers").query(Integer.class).single()).isZero();
    assertThat(activities()).containsExactly("SERVER_ADDED web", "SERVER_REMOVED web");
  }

  @Test
  void anUnknownServerIsNotFound() throws Exception {
    String id = UUID.randomUUID().toString();
    expectError(probe(id), 404, "NOT_FOUND");
    expectError(confirm(id, "SHA256:x"), 404, "NOT_FOUND");
    expectError(edit(id, "web", "10.0.0.5", 22), 404, "NOT_FOUND");
    expectError(send(post(SERVERS + "/" + id + "/config-line"), READ_ONLY), 404, "NOT_FOUND");
    expectError(mvc.perform(delete(SERVERS + "/" + id).with(owner())), 404, "NOT_FOUND");
    expectError(probe("not-an-id"), 400, "BAD_REQUEST");
  }
}
