package uk.co.getsotto.access.requests;

import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.CannotCreateTransactionException;
import uk.co.getsotto.access.environments.EnvironmentCatalogue;
import uk.co.getsotto.access.identity.SottoIdentity;
import uk.co.getsotto.access.organisations.WorkflowCursors;
import uk.co.getsotto.access.sotto.WorkflowDelegation;

import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class WorkflowReadControllerTest {
    private static final String API = "/api/workflow/v1";
    private static final String TOKEN = "A".repeat(43);
    private final SottoIdentity actor = new SottoIdentity("https://sotto.test", "viewer");
    private final WorkflowDelegation delegation = mock(WorkflowDelegation.class);
    private final AccessRequests requests = mock(AccessRequests.class);
    private MockMvc mvc;

    @BeforeEach
    void configure() {
        when(delegation.authenticate(TOKEN)).thenReturn(actor);
        mvc = MockMvcBuilders.standaloneSetup(new WorkflowReadController(delegation, mock(WorkflowCursors.class),
                requests, mock(EnvironmentCatalogue.class))).build();
    }

    @Test
    void historyAcceptsMixedCaseUuidWithoutAcceptingShortenedForms() throws Exception {
        UUID id = UUID.fromString("abcdef01-abcd-abcd-abcd-abcdef012345");
        when(requests.detail(actor, id)).thenReturn(new AccessRequests.Detail(
                new AccessRequests.Request("Development", "viewer", null, "Pending"), List.of(),
                true, false, null, null, null, "team", "env"));
        mvc.perform(get(API + "/requests/ABCdef01-ABCD-abcd-ABCD-abcdef012345")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + TOKEN))
                .andExpect(status().isOk());
        mvc.perform(get(API + "/requests/1-1-1-1-1").header(HttpHeaders.AUTHORIZATION, "Bearer " + TOKEN))
                .andExpect(status().isNotFound());
        verify(requests).detail(actor, id);
        verifyNoMoreInteractions(requests);
    }

    @Test
    void acceptsMultipleBearerSpacesAndRejectsDuplicateOrMalformedValues() throws Exception {
        var path = API + "/orgs/team/my-requests";
        when(requests.workflowOwnRequests(actor, "team", null, false))
                .thenReturn(new AccessRequests.OwnPage(List.of(), false));
        mvc.perform(get(path).header(HttpHeaders.AUTHORIZATION, "bEaReR   " + TOKEN)).andExpect(status().isOk());
        mvc.perform(get(path).header(HttpHeaders.AUTHORIZATION, "Bearer " + TOKEN, "Bearer " + TOKEN))
                .andExpect(status().isUnauthorized());
        mvc.perform(get(path).header(HttpHeaders.AUTHORIZATION, "Bearer " + "-".repeat(42) + ","))
                .andExpect(status().isUnauthorized());
        verify(delegation).authenticate(TOKEN);
        verifyNoMoreInteractions(delegation);
    }

    @Test
    void returnsRetryableErrorWhenTheDatabaseCannotStartATransaction() throws Exception {
        when(requests.workflowOwnRequests(actor, "team", null, false))
                .thenThrow(new CannotCreateTransactionException("could not get JDBC connection"));
        mvc.perform(get(API + "/orgs/team/my-requests").header(HttpHeaders.AUTHORIZATION, "Bearer " + TOKEN))
                .andExpect(status().isServiceUnavailable())
                .andExpect(content().json("{\"error\":\"unavailable\"}"));
    }
}
