package io.github.jhipster.sample.web.rest;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import io.github.jhipster.sample.IntegrationTest;
import io.github.jhipster.sample.security.AuthoritiesConstants;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MockMvc;

/**
 * The difference between 401 and 403:
 * <ul>
 *   <li>401 Unauthorized: we do not know who you are (no token, or an invalid or expired token).</li>
 *   <li>403 Forbidden: we know who you are, but your role is not allowed to call this endpoint.</li>
 * </ul>
 * Object level rules (someone else's bank account) answer 404 instead; those are tested in
 * {@link BankAccountOwnershipIT} and {@link OperationOwnershipIT}.
 */
@IntegrationTest
@AutoConfigureMockMvc
class AccessRulesIT {

    @Autowired
    private MockMvc mvc;

    @Test
    void anonymousCallerGets401OnProtectedEndpoints() throws Exception {
        mvc.perform(get("/api/bank-accounts")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/operations")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/labels")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/account")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/admin/users")).andExpect(status().isUnauthorized());
    }

    @Test
    void anonymousCallerCanUsePublicEndpoints() throws Exception {
        // GET /api/authenticate answers 401 by design: it is the "am I logged in?" check, and the answer is no.
        mvc.perform(get("/api/authenticate")).andExpect(status().isUnauthorized());
        // Password reset is public and answers 200 even for an unknown e-mail (no user enumeration).
        mvc.perform(post("/api/account/reset-password/init").content("nobody@example.com")).andExpect(status().isOk());
    }

    @Test
    @WithMockUser(username = "plain-user", authorities = AuthoritiesConstants.USER)
    void regularUserGets403OnAdminEndpoints() throws Exception {
        // Blocked by the URL rule for /api/admin/** in SecurityConfiguration.
        mvc.perform(get("/api/admin/users")).andExpect(status().isForbidden());
        // Blocked by @PreAuthorize on AuthorityResource.
        mvc.perform(get("/api/authorities")).andExpect(status().isForbidden());
        // Management endpoints other than health/info/prometheus are admin only.
        mvc.perform(get("/management/env")).andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(username = "plain-user", authorities = AuthoritiesConstants.USER)
    void regularUserCanCallUserEndpoints() throws Exception {
        mvc.perform(get("/api/bank-accounts")).andExpect(status().isOk());
        mvc.perform(get("/api/operations")).andExpect(status().isOk());
        mvc.perform(get("/api/labels")).andExpect(status().isOk());
    }

    @Test
    @WithMockUser(username = "admin-user", authorities = AuthoritiesConstants.ADMIN)
    void adminCanCallAdminEndpoints() throws Exception {
        mvc.perform(get("/api/admin/users")).andExpect(status().isOk());
        mvc.perform(get("/api/authorities")).andExpect(status().isOk());
    }
}
