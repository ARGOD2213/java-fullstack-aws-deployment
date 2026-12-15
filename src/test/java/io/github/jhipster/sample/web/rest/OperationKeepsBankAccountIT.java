package io.github.jhipster.sample.web.rest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.jhipster.sample.IntegrationTest;
import io.github.jhipster.sample.domain.BankAccount;
import io.github.jhipster.sample.domain.Operation;
import io.github.jhipster.sample.repository.BankAccountRepository;
import io.github.jhipster.sample.repository.OperationRepository;
import io.github.jhipster.sample.security.AuthoritiesConstants;
import io.github.jhipster.sample.service.dto.BankAccountDTO;
import io.github.jhipster.sample.service.dto.OperationDTO;
import java.math.BigDecimal;
import java.time.Instant;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MockMvc;

/**
 * Saving an operation only links it to a bank account. The account fields sent inside the operation request (name,
 * balance, version) must never be written to the bank account row.
 *
 * <p>Not {@code @Transactional}, so every request commits for real. Rows are removed after each test.
 */
@IntegrationTest
@AutoConfigureMockMvc
@WithMockUser(authorities = AuthoritiesConstants.ADMIN)
class OperationKeepsBankAccountIT {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private ObjectMapper om;

    @Autowired
    private BankAccountRepository bankAccountRepository;

    @Autowired
    private OperationRepository operationRepository;

    private BankAccount bankAccount;

    private Operation operation;

    @BeforeEach
    void createAccountAndOperation() {
        bankAccount = bankAccountRepository.saveAndFlush(new BankAccount().name("main-account").balance(new BigDecimal("100.00")));
        operation = operationRepository.saveAndFlush(
            new Operation().date(Instant.now()).description("rent").amount(new BigDecimal("-50.00")).bankAccount(bankAccount)
        );
    }

    @AfterEach
    void removeRows() {
        operationRepository.deleteAll(operationRepository.findAll());
        bankAccountRepository.deleteById(bankAccount.getId());
    }

    @Test
    void patchOperationDoesNotChangeTheLinkedAccount() throws Exception {
        OperationDTO patch = new OperationDTO();
        patch.setId(operation.getId());
        patch.setDescription("rent december");
        patch.setBankAccount(accountWithWrongFields());

        mvc.perform(
            patch("/api/operations/{id}", operation.getId())
                .contentType("application/merge-patch+json")
                .content(om.writeValueAsBytes(patch))
        )
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.description").value("rent december"));

        assertAccountUnchanged();
    }

    @Test
    void postOperationDoesNotChangeTheLinkedAccount() throws Exception {
        OperationDTO newOperation = new OperationDTO();
        newOperation.setDate(Instant.now());
        newOperation.setAmount(new BigDecimal("-10.00"));
        newOperation.setBankAccount(accountWithWrongFields());

        mvc.perform(post("/api/operations").contentType(MediaType.APPLICATION_JSON).content(om.writeValueAsBytes(newOperation)))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.bankAccount.id").value(bankAccount.getId()));

        assertAccountUnchanged();
    }

    /** The right account id, but a name, balance and version that do not match the stored row. */
    private BankAccountDTO accountWithWrongFields() {
        BankAccountDTO account = new BankAccountDTO();
        account.setId(bankAccount.getId());
        account.setName("renamed-through-operation");
        account.setBalance(new BigDecimal("999999.00"));
        account.setVersion(42L);
        return account;
    }

    private void assertAccountUnchanged() {
        BankAccount stored = bankAccountRepository.findById(bankAccount.getId()).orElseThrow();
        assertThat(stored.getName()).isEqualTo("main-account");
        assertThat(stored.getBalance()).isEqualByComparingTo("100.00");
        assertThat(stored.getVersion()).isZero();
    }
}
