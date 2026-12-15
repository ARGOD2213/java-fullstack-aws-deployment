package io.github.jhipster.sample.web.rest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.jhipster.sample.IntegrationTest;
import io.github.jhipster.sample.domain.BankAccount;
import io.github.jhipster.sample.domain.Operation;
import io.github.jhipster.sample.domain.User;
import io.github.jhipster.sample.repository.BankAccountRepository;
import io.github.jhipster.sample.repository.OperationRepository;
import io.github.jhipster.sample.repository.UserRepository;
import io.github.jhipster.sample.security.AuthoritiesConstants;
import io.github.jhipster.sample.service.dto.BankAccountDTO;
import io.github.jhipster.sample.service.dto.OperationDTO;
import io.github.jhipster.sample.service.mapper.OperationMapper;
import java.math.BigDecimal;
import java.time.Instant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

/**
 * An operation belongs to the owner of its bank account. Regular users only see and change operations on their own
 * accounts and cannot book operations against someone else's account; administrators may manage all of them.
 */
@IntegrationTest
@AutoConfigureMockMvc
@Transactional
class OperationOwnershipIT {

    private static final String API = "/api/operations";

    @Autowired
    private MockMvc mvc;

    @Autowired
    private ObjectMapper om;

    @Autowired
    private OperationRepository operationRepository;

    @Autowired
    private OperationMapper operationMapper;

    @Autowired
    private BankAccountRepository bankAccountRepository;

    @Autowired
    private UserRepository userRepository;

    private BankAccount usersAccount;
    private BankAccount adminsAccount;
    private Operation usersOperation;
    private Operation adminsOperation;

    @BeforeEach
    void setUp() {
        User user = userRepository.findOneByLogin("user").orElseThrow();
        User admin = userRepository.findOneByLogin("admin").orElseThrow();
        usersAccount = bankAccountRepository.saveAndFlush(new BankAccount().name("user-checking").balance(BigDecimal.TEN).user(user));
        adminsAccount = bankAccountRepository.saveAndFlush(new BankAccount().name("admin-savings").balance(BigDecimal.TEN).user(admin));
        usersOperation = operationRepository.saveAndFlush(operation("user-coffee", usersAccount));
        adminsOperation = operationRepository.saveAndFlush(operation("admin-salary", adminsAccount));
    }

    private static Operation operation(String description, BankAccount account) {
        return new Operation()
            .date(Instant.parse("2026-01-01T10:00:00Z"))
            .description(description)
            .amount(BigDecimal.ONE)
            .bankAccount(account);
    }

    private static OperationDTO newOperationOn(BankAccount account) {
        OperationDTO dto = new OperationDTO();
        dto.setDate(Instant.parse("2026-02-01T10:00:00Z"));
        dto.setDescription("new");
        dto.setAmount(new BigDecimal("2"));
        if (account != null) {
            BankAccountDTO target = new BankAccountDTO();
            target.setId(account.getId());
            dto.setBankAccount(target);
        }
        return dto;
    }

    @Test
    @WithMockUser(username = "user")
    void userListsOnlyOperationsOnOwnAccounts() throws Exception {
        mvc.perform(get(API + "?size=100"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.[*].description").value(hasItem("user-coffee")))
            .andExpect(jsonPath("$.[*].description").value(not(hasItem("admin-salary"))));
    }

    @Test
    @WithMockUser(username = "user")
    void userCannotReadOrDeleteSomeoneElsesOperation() throws Exception {
        mvc.perform(get(API + "/{id}", adminsOperation.getId())).andExpect(status().isNotFound());
        mvc.perform(get(API + "/{id}", usersOperation.getId())).andExpect(status().isOk());
        mvc.perform(delete(API + "/{id}", adminsOperation.getId())).andExpect(status().isNotFound());
        assertThat(operationRepository.findById(adminsOperation.getId())).isPresent();
    }

    @Test
    @WithMockUser(username = "user")
    void userCannotUpdateSomeoneElsesOperation() throws Exception {
        OperationDTO dto = operationMapper.toDto(adminsOperation);
        dto.setAmount(new BigDecimal("999"));

        mvc.perform(
            put(API + "/{id}", adminsOperation.getId())
                .contentType(MediaType.APPLICATION_JSON)
                .content(om.writeValueAsBytes(dto))
        ).andExpect(status().isBadRequest());
        mvc.perform(
            patch(API + "/{id}", adminsOperation.getId())
                .contentType("application/merge-patch+json")
                .content(om.writeValueAsBytes(dto))
        ).andExpect(status().isBadRequest());

        assertThat(operationRepository.findById(adminsOperation.getId()).orElseThrow().getAmount()).isEqualByComparingTo("1");
    }

    @Test
    @WithMockUser(username = "user")
    void userCannotBookOperationsOnSomeoneElsesAccount() throws Exception {
        long before = operationRepository.count();
        mvc.perform(
            post(API)
                .contentType(MediaType.APPLICATION_JSON)
                .content(om.writeValueAsBytes(newOperationOn(adminsAccount)))
        ).andExpect(status().isBadRequest());
        mvc.perform(
            post(API)
                .contentType(MediaType.APPLICATION_JSON)
                .content(om.writeValueAsBytes(newOperationOn(null)))
        ).andExpect(status().isBadRequest());
        assertThat(operationRepository.count()).isEqualTo(before);

        mvc.perform(
            post(API)
                .contentType(MediaType.APPLICATION_JSON)
                .content(om.writeValueAsBytes(newOperationOn(usersAccount)))
        ).andExpect(status().isCreated());
    }

    @Test
    @WithMockUser(username = "user")
    void userCannotMoveOwnOperationToSomeoneElsesAccount() throws Exception {
        OperationDTO dto = operationMapper.toDto(usersOperation);
        BankAccountDTO target = new BankAccountDTO();
        target.setId(adminsAccount.getId());
        dto.setBankAccount(target);

        mvc.perform(
            patch(API + "/{id}", usersOperation.getId())
                .contentType("application/merge-patch+json")
                .content(om.writeValueAsBytes(dto))
        ).andExpect(status().isBadRequest());

        assertThat(
            operationRepository.findOneWithEagerRelationships(usersOperation.getId()).orElseThrow().getBankAccount().getId()
        ).isEqualTo(usersAccount.getId());
    }

    @Test
    @WithMockUser(username = "admin", authorities = AuthoritiesConstants.ADMIN)
    void adminSeesAllOperations() throws Exception {
        mvc.perform(get(API + "?size=100"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.[*].description").value(hasItem("user-coffee")))
            .andExpect(jsonPath("$.[*].description").value(hasItem("admin-salary")));
        mvc.perform(get(API + "/{id}", usersOperation.getId())).andExpect(status().isOk());
    }
}
