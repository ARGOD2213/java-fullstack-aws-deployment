package io.github.jhipster.sample.web.rest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.jhipster.sample.IntegrationTest;
import io.github.jhipster.sample.domain.BankAccount;
import io.github.jhipster.sample.repository.BankAccountRepository;
import io.github.jhipster.sample.security.AuthoritiesConstants;
import io.github.jhipster.sample.service.dto.BankAccountDTO;
import io.github.jhipster.sample.service.mapper.BankAccountMapper;
import io.github.jhipster.sample.web.rest.errors.ErrorConstants;
import java.math.BigDecimal;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MockMvc;

/**
 * Optimistic locking on bank accounts: an update based on an old copy of the account is refused with 409 Conflict
 * instead of silently overwriting a newer change (the "lost update" problem).
 *
 * <p>Not {@code @Transactional}, so every request commits for real, like in production. Rows are removed after each test.
 */
@IntegrationTest
@AutoConfigureMockMvc
@WithMockUser(authorities = AuthoritiesConstants.ADMIN)
class BankAccountOptimisticLockingIT {

    private static final String API = "/api/bank-accounts/{id}";

    @Autowired
    private MockMvc mvc;

    @Autowired
    private ObjectMapper om;

    @Autowired
    private BankAccountRepository bankAccountRepository;

    @Autowired
    private BankAccountMapper bankAccountMapper;

    private BankAccount bankAccount;

    @BeforeEach
    void createAccount() {
        bankAccount = bankAccountRepository.saveAndFlush(new BankAccount().name("locking-account").balance(new BigDecimal("100.00")));
    }

    @AfterEach
    void removeAccount() {
        bankAccountRepository.deleteById(bankAccount.getId());
    }

    @Test
    void newAccountStartsAtVersionZeroAndEachUpdateIncreasesIt() throws Exception {
        assertThat(bankAccount.getVersion()).isZero();

        BankAccountDTO dto = bankAccountMapper.toDto(bankAccount);
        dto.setBalance(new BigDecimal("150.00"));
        mvc.perform(put(API, bankAccount.getId()).contentType(MediaType.APPLICATION_JSON).content(om.writeValueAsBytes(dto)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.version").value(1));
    }

    @Test
    void putWithStaleVersionIsRefusedWith409() throws Exception {
        // Two people open the same account, both see version 0.
        BankAccountDTO firstCopy = bankAccountMapper.toDto(bankAccount);
        BankAccountDTO secondCopy = bankAccountMapper.toDto(bankAccount);

        // The first one saves: version becomes 1.
        firstCopy.setBalance(new BigDecimal("150.00"));
        mvc.perform(
            put(API, bankAccount.getId()).contentType(MediaType.APPLICATION_JSON).content(om.writeValueAsBytes(firstCopy))
        ).andExpect(status().isOk());

        // The second one saves the old copy (still version 0): refused, the first change is kept.
        secondCopy.setBalance(new BigDecimal("80.00"));
        mvc.perform(put(API, bankAccount.getId()).contentType(MediaType.APPLICATION_JSON).content(om.writeValueAsBytes(secondCopy)))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.message").value(ErrorConstants.ERR_CONCURRENCY_FAILURE));

        BankAccount stored = bankAccountRepository.findById(bankAccount.getId()).orElseThrow();
        assertThat(stored.getBalance()).isEqualByComparingTo("150.00");
        assertThat(stored.getVersion()).isEqualTo(1L);
    }

    @Test
    void patchWithStaleVersionIsRefusedWith409() throws Exception {
        BankAccountDTO firstPatch = new BankAccountDTO();
        firstPatch.setId(bankAccount.getId());
        firstPatch.setVersion(0L);
        firstPatch.setName("renamed");
        mvc.perform(patch(API, bankAccount.getId()).contentType("application/merge-patch+json").content(om.writeValueAsBytes(firstPatch)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.version").value(1));

        BankAccountDTO stalePatch = new BankAccountDTO();
        stalePatch.setId(bankAccount.getId());
        stalePatch.setVersion(0L);
        stalePatch.setName("renamed again");
        mvc.perform(
            patch(API, bankAccount.getId()).contentType("application/merge-patch+json").content(om.writeValueAsBytes(stalePatch))
        ).andExpect(status().isConflict());

        assertThat(bankAccountRepository.findById(bankAccount.getId()).orElseThrow().getName()).isEqualTo("renamed");
    }

    @Test
    void updateWithoutVersionIsStillAccepted() throws Exception {
        BankAccountDTO dto = bankAccountMapper.toDto(bankAccount);
        dto.setVersion(null);
        dto.setName("no-version-client");
        mvc.perform(put(API, bankAccount.getId()).contentType(MediaType.APPLICATION_JSON).content(om.writeValueAsBytes(dto)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.version").value(1));
    }

    @Test
    void hibernateRejectsSavingAStaleCopyEvenWithoutTheServiceCheck() {
        // Simulates two updates that passed the service check at the same moment: the slower one still holds version 0.
        BankAccount staleCopy = bankAccountRepository.findById(bankAccount.getId()).orElseThrow();

        BankAccount freshCopy = bankAccountRepository.findById(bankAccount.getId()).orElseThrow();
        freshCopy.setBalance(new BigDecimal("150.00"));
        bankAccountRepository.saveAndFlush(freshCopy);

        staleCopy.setBalance(new BigDecimal("80.00"));
        assertThatThrownBy(() -> bankAccountRepository.saveAndFlush(staleCopy)).isInstanceOf(ObjectOptimisticLockingFailureException.class);
    }
}
