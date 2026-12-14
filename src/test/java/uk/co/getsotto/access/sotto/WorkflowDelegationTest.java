package uk.co.getsotto.access.sotto;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpHeaders;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.Base64;
import java.util.Map;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.jwk.Curve;
import com.nimbusds.jose.jwk.gen.ECKeyGenerator;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.ArgumentCaptor;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;
import uk.co.getsotto.access.identity.SottoIdentity;
import uk.co.getsotto.access.identity.SottoRegistration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class WorkflowDelegationTest {
    private static final String ISSUER = "https://sotto.test/integrations/access/oidc";
    private static final String TOKEN = "opaque-workflow-token";

    private final HttpClient http = mock(HttpClient.class);
    private final JsonMapper json = new JsonMapper();
    private WorkflowDelegation delegation;

    @BeforeEach
    void configure() throws Exception {
        var registration = new SottoRegistration(URI.create(ISSUER),
                URI.create("https://access.test/login/oauth2/code/sotto"), "registered-access",
                Path.of("private"), Path.of("public"));
        var key = new ECKeyGenerator(Curve.P_256).algorithm(JWSAlgorithm.ES256).keyID(registration.clientId()).generate();
        delegation = new WorkflowDelegation(new SottoClient(registration, http, key, json), registration);
    }

    @Test
    void introspectsEachCallUsingAFreshBodySignedPostToTheFixedRoute() throws Exception {
        respond(200, activeClaims());
        assertThat(delegation.authenticate(TOKEN)).isEqualTo(new SottoIdentity(ISSUER, "alice"));
        respond(200, "{\"active\":false}");
        assertThatThrownBy(() -> delegation.authenticate(TOKEN)).isInstanceOf(WorkflowDelegation.Invalid.class);

        var requests = ArgumentCaptor.forClass(HttpRequest.class);
        verify(http, times(2)).send(requests.capture(), any());
        var first = requests.getAllValues().getFirst();
        assertThat(first.uri()).isEqualTo(URI.create("https://sotto.test/integrations/access/workflow/v1/introspect"));
        assertThat(first.method()).isEqualTo("POST");
        var headers = first.headers();
        assertThat(headers.firstValue("Authorization")).isEmpty();
        assertThat(headers.firstValue("Signature")).isPresent();
        assertThat(headers.firstValue("Signature-Input").orElseThrow())
                .contains("\"@method\"", "\"@target-uri\"", "\"content-digest\"")
                .isNotEqualTo(requests.getValue().headers().firstValue("Signature-Input").orElseThrow());
        byte[] body = ("{\"token\":\"" + TOKEN + "\"}").getBytes(StandardCharsets.UTF_8);
        var digest = MessageDigest.getInstance("SHA-256").digest(body);
        assertThat(headers.firstValue("Content-Digest"))
                .contains("sha-256=:" + Base64.getEncoder().encodeToString(digest) + ":");
    }

    @ParameterizedTest
    @CsvSource({
        "scope, '\"workflow:read workflow:write\"'",
        "iss, '\"https://other.test/integrations/access/oidc\"'",
        "aud, '[\"registered-access\"]'",
        "client_id, '\"registered-access\"'",
        "version, 1.0",
        "sub, '\" \"'",
        "exp, 1",
        "exp, 9999999999.5",
        "exp, '\"9999999999\"'",
        "exp, 9223372036854775808"
    })
    void rejectsInvalidClaims(String field, String replacement) throws Exception {
        var object = (ObjectNode) json.readTree(activeClaims());
        object.set(field, json.readTree(replacement));
        respond(200, json.writeValueAsString(object));
        assertThatThrownBy(() -> delegation.authenticate(TOKEN)).isInstanceOf(WorkflowDelegation.Invalid.class);
    }

    @Test
    void rejectsMissingTokensWithoutContactingSotto() {
        assertThatThrownBy(() -> delegation.authenticate(null)).isInstanceOf(WorkflowDelegation.Invalid.class);
        assertThatThrownBy(() -> delegation.authenticate(" ")).isInstanceOf(WorkflowDelegation.Invalid.class);
        verifyNoInteractions(http);
    }

    @Test
    void reportsTransportAndIssuerFailuresWithoutExposingAuthenticationDetails() throws Exception {
        respond(503, TOKEN);
        assertUnavailable();
        respond(401, TOKEN);
        assertUnavailable();
        respond(200, TOKEN);
        assertUnavailable();
        respond(200, "{\"active\":\"true\"}");
        assertUnavailable();
        when(http.send(any(), any())).thenThrow(new HttpTimeoutException(TOKEN));
        assertUnavailable();
    }

    private void assertUnavailable() {
        assertThatThrownBy(() -> delegation.authenticate(TOKEN))
                .isInstanceOf(WorkflowDelegation.Unavailable.class)
                .hasNoCause()
                .hasMessageNotContaining(TOKEN);
    }

    private String activeClaims() {
        return """
                {"active":true,"iss":"%s","aud":"registered-access","client_id":"sotto-access-cli",
                 "scope":"workflow:read","sub":"alice","version":1,"exp":%d}
                """.formatted(ISSUER, Instant.now().plusSeconds(120).getEpochSecond());
    }

    @SuppressWarnings("unchecked")
    private void respond(int status, String body) throws Exception {
        HttpResponse<byte[]> response = mock(HttpResponse.class);
        when(response.statusCode()).thenReturn(status);
        when(response.body()).thenReturn(body.getBytes(StandardCharsets.UTF_8));
        when(response.headers()).thenReturn(HttpHeaders.of(Map.of(), (name, value) -> true));
        when(http.send(any(), org.mockito.ArgumentMatchers.<HttpResponse.BodyHandler<byte[]>>any())).thenReturn(response);
    }
}
