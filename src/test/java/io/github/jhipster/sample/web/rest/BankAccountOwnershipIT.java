package io.github.jhipster.sample.web.rest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.jhipster.sample.IntegrationTest;
import io.github.jhipster.sample.domain.BankAccount;
import io.github.jhipster.sample.domain.User;
import io.github.jhipster.sample.repository.BankAccountRepository;
import io.github.jhipster.sample.repository.UserRepository;
import io.github.jhipster.sample.security.AuthoritiesConstants;
import io.github.jhipster.sample.service.dto.BankAccountDTO;
import io.github.jhipster.sample.service.dto.UserDTO;
import io.github.jhipster.sample.service.mapper.BankAccountMapper;
import java.math.BigDecimal;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

/**
 * Regular users may only see and change their own bank accounts; administrators may manage all of them.
 * Accounts owned by someone else behave as if they did not exist (no information leak through 403 vs 404).
 */
@IntegrationTest
@AutoConfigureMockMvc
@Transactional
class BankAccountOwnershipIT {

    private static final String API = "/api/bank-accounts";

    @Autowired
    private MockMvc mvc;

    @Autowired
    private ObjectMapper om;

    @Autowired
    private BankAccountRepository bankAccountRepository;

    @Autowired
    private BankAccountMapper bankAccountMapper;

    @Autowired
    private UserRepository userRepository;

    private User user;
    private User admin;
    private BankAccount usersAccount;
    private BankAccount adminsAccount;

    @BeforeEach
    void setUp() {
        user = userRepository.findOneByLogin("user").orElseThrow();
        admin = userRepository.findOneByLogin("admin").orElseThrow();
        usersAccount = bankAccountRepository.saveAndFlush(
            new BankAccount().name("user-checking").balance(new BigDecimal("100")).user(user)
        );
        adminsAccount = bankAccountRepository.saveAndFlush(
            new BankAccount().name("admin-savings").balance(new BigDecimal("5000")).user(admin)
        );
    }

    @Test
    @WithMockUser(username = "user")
    void userListsOnlyOwnAccounts() throws Exception {
        mvc.perform(get(API))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.[*].name").value(hasItem("user-checking")))
            .andExpect(jsonPath("$.[*].name").value(not(hasItem("admin-savings"))));
    }

    @Test
    @WithMockUser(username = "user")
    void userCannotReadSomeoneElsesAccount() throws Exception {
        mvc.perform(get(API + "/{id}", adminsAccount.getId())).andExpect(status().isNotFound());
        mvc.perform(get(API + "/{id}", usersAccount.getId())).andExpect(status().isOk());
    }

    @Test
    @WithMockUser(username = "user")
    void userCannotUpdateSomeoneElsesAccount() throws Exception {
        BankAccountDTO dto = bankAccountMapper.toDto(adminsAccount);
        dto.setBalance(new BigDecimal("0"));

        mvc.perform(
            put(API + "/{id}", adminsAccount.getId())
                .contentType(MediaType.APPLICATION_JSON)
                .content(om.writeValueAsBytes(dto))
        ).andExpect(status().isBadRequest());
        mvc.perform(
            patch(API + "/{id}", adminsAccount.getId())
                .contentType("application/merge-patch+json")
                .content(om.writeValueAsBytes(dto))
        ).andExpect(status().isBadRequest());

        assertThat(bankAccountRepository.findById(adminsAccount.getId()).orElseThrow().getBalance()).isEqualByComparingTo("5000");
    }

    @Test
    @WithMockUser(username = "user")
    void userCannotDeleteSomeoneElsesAccount() throws Exception {
        mvc.perform(delete(API + "/{id}", adminsAccount.getId())).andExpect(status().isNotFound());
        assertThat(bankAccountRepository.findById(adminsAccount.getId())).isPresent();
    }

    @Test
    @WithMockUser(username = "user")
    void newAccountIsAlwaysOwnedByTheCaller() throws Exception {
        BankAccountDTO dto = new BankAccountDTO();
        dto.setName("sneaky");
        dto.setBalance(new BigDecimal("1"));
        UserDTO someoneElse = new UserDTO();
        someoneElse.setId(admin.getId());
        someoneElse.setLogin(admin.getLogin());
        dto.setUser(someoneElse);

        String body = mvc
            .perform(post(API).contentType(MediaType.APPLICATION_JSON).content(om.writeValueAsBytes(dto)))
            .andExpect(status().isCreated())
            .andReturn()
            .getResponse()
            .getContentAsString();

        Long id = om.readValue(body, BankAccountDTO.class).getId();
        assertThat(bankAccountRepository.findById(id).orElseThrow().getUser().getLogin()).isEqualTo("user");
    }

    @Test
    @WithMockUser(username = "user")
    void userCannotTransferOwnershipOfOwnAccount() throws Exception {
        BankAccountDTO dto = bankAccountMapper.toDto(usersAccount);
        UserDTO someoneElse = new UserDTO();
        someoneElse.setId(admin.getId());
        someoneElse.setLogin(admin.getLogin());
        dto.setUser(someoneElse);

        mvc.perform(
            put(API + "/{id}", usersAccount.getId())
                .contentType(MediaType.APPLICATION_JSON)
                .content(om.writeValueAsBytes(dto))
        ).andExpect(status().isOk());

        assertThat(bankAccountRepository.findById(usersAccount.getId()).orElseThrow().getUser().getLogin()).isEqualTo("user");
    }

    @Test
    @WithMockUser(username = "admin", authorities = AuthoritiesConstants.ADMIN)
    void adminSeesAndManagesAllAccounts() throws Exception {
        mvc.perform(get(API))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.[*].name").value(hasItem("user-checking")))
            .andExpect(jsonPath("$.[*].name").value(hasItem("admin-savings")));
        mvc.perform(get(API + "/{id}", usersAccount.getId())).andExpect(status().isOk());
        mvc.perform(delete(API + "/{id}", usersAccount.getId())).andExpect(status().isNoContent());
        assertThat(bankAccountRepository.findById(usersAccount.getId())).isEmpty();
    }

    @Test
    void anonymousCallerIsRejected() throws Exception {
        mvc.perform(get(API)).andExpect(status().isUnauthorized());
    }
}
