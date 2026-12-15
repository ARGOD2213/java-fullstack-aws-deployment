package io.github.jhipster.sample.web.rest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import io.github.jhipster.sample.IntegrationTest;
import io.github.jhipster.sample.domain.BankAccount;
import io.github.jhipster.sample.domain.Label;
import io.github.jhipster.sample.domain.Operation;
import io.github.jhipster.sample.repository.BankAccountRepository;
import io.github.jhipster.sample.repository.LabelRepository;
import io.github.jhipster.sample.repository.OperationRepository;
import io.github.jhipster.sample.security.AuthoritiesConstants;
import java.math.BigDecimal;
import java.time.Instant;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MockMvc;

/**
 * Deleting a row that other rows still point to is rejected by the database foreign keys. The API answers
 * {@code 409 Conflict} for that (mapped in {@code ExceptionTranslator}), not {@code 500}.
 *
 * <p>This class is deliberately not {@code @Transactional}: the foreign key is only checked when the request's own
 * transaction commits, and a test transaction would never commit. The rows are removed again after each test.
 */
@IntegrationTest
@AutoConfigureMockMvc
@WithMockUser(authorities = AuthoritiesConstants.ADMIN)
class ReferentialIntegrityIT {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private BankAccountRepository bankAccountRepository;

    @Autowired
    private OperationRepository operationRepository;

    @Autowired
    private LabelRepository labelRepository;

    private BankAccount bankAccount;
    private Label label;
    private Operation operation;

    @BeforeEach
    void createAccountWithLabelledOperation() {
        bankAccount = bankAccountRepository.saveAndFlush(new BankAccount().name("integrity-account").balance(BigDecimal.TEN));
        label = labelRepository.saveAndFlush(new Label().label("integrity-label"));
        operation = operationRepository.saveAndFlush(
            new Operation().date(Instant.now()).amount(BigDecimal.ONE).bankAccount(bankAccount).addLabel(label)
        );
    }

    @AfterEach
    void removeRows() {
        operationRepository.deleteById(operation.getId());
        labelRepository.deleteById(label.getId());
        bankAccountRepository.deleteById(bankAccount.getId());
    }

    @Test
    void deletingBankAccountThatStillHasOperationsAnswers409() throws Exception {
        mvc.perform(delete("/api/bank-accounts/{id}", bankAccount.getId())).andExpect(status().isConflict());
        assertThat(bankAccountRepository.findById(bankAccount.getId())).isPresent();
    }

    @Test
    void deletingLabelThatIsStillUsedAnswers409() throws Exception {
        mvc.perform(delete("/api/labels/{id}", label.getId())).andExpect(status().isConflict());
        assertThat(labelRepository.findById(label.getId())).isPresent();
    }

    @Test
    void deletingOperationFirstThenBankAccountWorks() throws Exception {
        mvc.perform(delete("/api/operations/{id}", operation.getId())).andExpect(status().isNoContent());
        mvc.perform(delete("/api/bank-accounts/{id}", bankAccount.getId())).andExpect(status().isNoContent());
        assertThat(bankAccountRepository.findById(bankAccount.getId())).isEmpty();
    }
}
