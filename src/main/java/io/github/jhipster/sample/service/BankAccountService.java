package io.github.jhipster.sample.service;

import io.github.jhipster.sample.domain.BankAccount;
import io.github.jhipster.sample.domain.User;
import io.github.jhipster.sample.repository.BankAccountRepository;
import io.github.jhipster.sample.repository.UserRepository;
import io.github.jhipster.sample.security.AuthoritiesConstants;
import io.github.jhipster.sample.security.SecurityUtils;
import io.github.jhipster.sample.service.dto.BankAccountDTO;
import io.github.jhipster.sample.service.mapper.BankAccountMapper;
import java.util.List;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Business logic for bank accounts.
 *
 * <p><b>Ownership rule</b> (the protection against IDOR, "insecure direct object reference"):
 * <ul>
 *   <li>A user with {@code ROLE_ADMIN} can see and change every bank account.</li>
 *   <li>Any other user can only see and change the accounts whose {@code user} is themselves.</li>
 *   <li>Accounts created by a regular user are always assigned to that user, and a regular user can never move an
 *       account to someone else.</li>
 *   <li>An account owned by someone else is treated exactly like an account that does not exist, so a caller cannot
 *       find out which ids exist by trying them.</li>
 * </ul>
 *
 * <p>Every public method runs in one database transaction (class level {@link Transactional}). If a method throws a
 * runtime exception, everything it wrote is rolled back.
 */
@Service
@Transactional
public class BankAccountService {

    private static final Logger LOG = LoggerFactory.getLogger(BankAccountService.class);

    private final BankAccountRepository bankAccountRepository;

    private final BankAccountMapper bankAccountMapper;

    private final UserRepository userRepository;

    public BankAccountService(
        BankAccountRepository bankAccountRepository,
        BankAccountMapper bankAccountMapper,
        UserRepository userRepository
    ) {
        this.bankAccountRepository = bankAccountRepository;
        this.bankAccountMapper = bankAccountMapper;
        this.userRepository = userRepository;
    }

    /**
     * Creates a new bank account.
     *
     * @param bankAccountDTO the account to create (its id must be null, the controller checks that).
     * @return the saved account, with its new id.
     */
    public BankAccountDTO create(BankAccountDTO bankAccountDTO) {
        LOG.debug("Request to create BankAccount : {}", bankAccountDTO);
        BankAccount bankAccount = bankAccountMapper.toEntity(bankAccountDTO);
        if (!isCurrentUserAdmin()) {
            // A regular user can only open accounts for themselves, so the "user" sent in the request is ignored.
            bankAccount.setUser(getCurrentUser());
        }
        BankAccount savedAccount = bankAccountRepository.save(bankAccount);
        return bankAccountMapper.toDto(savedAccount);
    }

    /**
     * Replaces every field of an existing bank account (HTTP PUT).
     *
     * @param bankAccountDTO the new state of the account; its id says which account to change.
     * @return the saved account, or empty if the account does not exist or belongs to someone else.
     */
    public Optional<BankAccountDTO> update(BankAccountDTO bankAccountDTO) {
        LOG.debug("Request to update BankAccount : {}", bankAccountDTO);
        Optional<BankAccount> existingAccount = findAccessibleAccount(bankAccountDTO.getId());
        if (existingAccount.isEmpty()) {
            return Optional.empty();
        }

        BankAccount storedAccount = existingAccount.orElseThrow();
        checkVersionIsCurrent(storedAccount, bankAccountDTO.getVersion());

        BankAccount bankAccount = bankAccountMapper.toEntity(bankAccountDTO);
        // The version belongs to Hibernate: keep the stored value, Hibernate increases it when the UPDATE runs.
        bankAccount.setVersion(storedAccount.getVersion());
        if (!isCurrentUserAdmin()) {
            // Ownership cannot be transferred by a regular user: the owner stays the current user.
            bankAccount.setUser(getCurrentUser());
        }
        // saveAndFlush runs the UPDATE now, so the returned DTO already carries the new version number.
        BankAccount savedAccount = bankAccountRepository.saveAndFlush(bankAccount);
        return Optional.of(bankAccountMapper.toDto(savedAccount));
    }

    /**
     * Changes only the fields that are not null in the request (HTTP PATCH).
     *
     * @param bankAccountDTO the fields to change; its id says which account to change.
     * @return the saved account, or empty if the account does not exist or belongs to someone else.
     */
    public Optional<BankAccountDTO> partialUpdate(BankAccountDTO bankAccountDTO) {
        LOG.debug("Request to partially update BankAccount : {}", bankAccountDTO);
        Optional<BankAccount> existingAccount = findAccessibleAccount(bankAccountDTO.getId());
        if (existingAccount.isEmpty()) {
            return Optional.empty();
        }

        BankAccount bankAccount = existingAccount.orElseThrow();
        checkVersionIsCurrent(bankAccount, bankAccountDTO.getVersion());
        // The version belongs to Hibernate and must never be copied onto the loaded entity. A null field is skipped by
        // partialUpdate, so clearing it here keeps the stored version.
        bankAccountDTO.setVersion(null);

        if (!isCurrentUserAdmin()) {
            // Ownership cannot be transferred by a regular user. Clearing the field keeps the current owner.
            bankAccountDTO.setUser(null);
        }
        bankAccountMapper.partialUpdate(bankAccount, bankAccountDTO);
        // saveAndFlush runs the UPDATE now, so the returned DTO already carries the new version number.
        BankAccount savedAccount = bankAccountRepository.saveAndFlush(bankAccount);
        return Optional.of(bankAccountMapper.toDto(savedAccount));
    }

    /**
     * Lists bank accounts: every account for an admin, only their own accounts for anyone else.
     *
     * @param eagerload for admins, load each account's owner in the same SQL query (avoids one extra query per account).
     * @return the accounts the current user may see.
     */
    @Transactional(readOnly = true)
    public List<BankAccountDTO> findAll(boolean eagerload) {
        LOG.debug("Request to get all BankAccounts");
        List<BankAccount> bankAccounts;
        if (!isCurrentUserAdmin()) {
            bankAccounts = bankAccountRepository.findByUserIsCurrentUser();
        } else if (eagerload) {
            bankAccounts = bankAccountRepository.findAllWithEagerRelationships();
        } else {
            bankAccounts = bankAccountRepository.findAll();
        }
        return bankAccountMapper.toDto(bankAccounts);
    }

    /**
     * Gets one bank account.
     *
     * @param id the id of the account.
     * @return the account, or empty if it does not exist or belongs to someone else.
     */
    @Transactional(readOnly = true)
    public Optional<BankAccountDTO> findOne(Long id) {
        LOG.debug("Request to get BankAccount : {}", id);
        Optional<BankAccount> bankAccount = findAccessibleAccount(id);
        if (bankAccount.isEmpty()) {
            return Optional.empty();
        }
        return Optional.of(bankAccountMapper.toDto(bankAccount.orElseThrow()));
    }

    /**
     * Deletes a bank account.
     *
     * @param id the id of the account.
     * @return {@code false} if a regular user asked to delete an account that does not exist or is not theirs (nothing is
     * deleted then), {@code true} otherwise.
     */
    public boolean delete(Long id) {
        LOG.debug("Request to delete BankAccount : {}", id);
        if (!isCurrentUserAdmin() && findAccessibleAccount(id).isEmpty()) {
            return false;
        }
        bankAccountRepository.deleteById(id);
        return true;
    }

    /**
     * Loads a bank account if the current user may use it: admins may use any account, other users only their own.
     * {@link OperationService} also uses this to check the account an operation is booked on.
     *
     * @param id the id of the account.
     * @return the account, or empty if it does not exist or belongs to someone else.
     */
    public Optional<BankAccount> findAccessibleAccount(Long id) {
        Optional<BankAccount> bankAccount = bankAccountRepository.findOneWithEagerRelationships(id);
        if (bankAccount.isEmpty()) {
            return Optional.empty();
        }
        if (isCurrentUserAdmin() || isOwnedByCurrentUser(bankAccount.orElseThrow())) {
            return bankAccount;
        }
        // Someone else's account: answer as if it did not exist.
        return Optional.empty();
    }

    /**
     * @param bankAccount the account to check.
     * @return {@code true} if the logged-in user is the owner of the account.
     */
    public boolean isOwnedByCurrentUser(BankAccount bankAccount) {
        User owner = bankAccount.getUser();
        if (owner == null) {
            return false;
        }
        Optional<String> currentLogin = SecurityUtils.getCurrentUserLogin();
        return currentLogin.isPresent() && currentLogin.orElseThrow().equals(owner.getLogin());
    }

    /**
     * Optimistic locking check for PUT and PATCH. The client sends back the version it read. If the stored version is
     * different, someone else saved the account in the meantime, and saving now would silently overwrite their change
     * (a "lost update"). The exception is answered with 409 Conflict by {@code ExceptionTranslator}.
     *
     * <p>A request without a version skips this check, so older clients keep working. Two updates that pass this check
     * at exactly the same moment are still caught: Hibernate's {@code where version = ?} on the UPDATE finds no row for
     * the slower one and throws the same kind of exception.
     */
    private static void checkVersionIsCurrent(BankAccount storedAccount, Long versionFromClient) {
        if (versionFromClient != null && !versionFromClient.equals(storedAccount.getVersion())) {
            throw new ObjectOptimisticLockingFailureException(BankAccount.class, storedAccount.getId());
        }
    }

    private static boolean isCurrentUserAdmin() {
        return SecurityUtils.hasCurrentUserThisAuthority(AuthoritiesConstants.ADMIN);
    }

    private User getCurrentUser() {
        Optional<String> currentLogin = SecurityUtils.getCurrentUserLogin();
        if (currentLogin.isPresent()) {
            Optional<User> currentUser = userRepository.findOneByLogin(currentLogin.orElseThrow());
            if (currentUser.isPresent()) {
                return currentUser.orElseThrow();
            }
        }
        // Happens only if the user was deleted after their JWT was issued: the token is still valid but the user is gone.
        throw new BankAccountAccessException("Current user not found", "usernotfound");
    }
}
