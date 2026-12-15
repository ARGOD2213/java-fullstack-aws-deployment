package io.github.jhipster.sample.service;

import io.github.jhipster.sample.domain.BankAccount;
import io.github.jhipster.sample.domain.Operation;
import io.github.jhipster.sample.repository.BankAccountRepository;
import io.github.jhipster.sample.repository.OperationRepository;
import io.github.jhipster.sample.security.AuthoritiesConstants;
import io.github.jhipster.sample.security.SecurityUtils;
import io.github.jhipster.sample.service.dto.BankAccountDTO;
import io.github.jhipster.sample.service.dto.OperationDTO;
import io.github.jhipster.sample.service.mapper.OperationMapper;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Business logic for operations (the money movements booked on a bank account).
 *
 * <p><b>Ownership rule</b>: an operation belongs to the owner of its bank account.
 * <ul>
 *   <li>A user with {@code ROLE_ADMIN} can see and change every operation.</li>
 *   <li>Any other user can only see and change operations on their own accounts, and can only book an operation on an
 *       account they own (checked by {@link #checkCurrentUserCanUseBankAccount}).</li>
 *   <li>An operation on someone else's account is treated exactly like an operation that does not exist.</li>
 * </ul>
 * The "does this account belong to the current user" rule itself lives in {@link BankAccountService}, so it is written
 * only once.
 *
 * <p>Note: saving an operation does not change the {@code balance} of its bank account. The balance is a plain field
 * that is only changed through the bank account endpoints.
 *
 * <p>Every public method runs in one database transaction (class level {@link Transactional}).
 */
@Service
@Transactional
public class OperationService {

    private static final Logger LOG = LoggerFactory.getLogger(OperationService.class);

    private final OperationRepository operationRepository;

    private final OperationMapper operationMapper;

    private final BankAccountService bankAccountService;

    private final BankAccountRepository bankAccountRepository;

    public OperationService(
        OperationRepository operationRepository,
        OperationMapper operationMapper,
        BankAccountService bankAccountService,
        BankAccountRepository bankAccountRepository
    ) {
        this.operationRepository = operationRepository;
        this.operationMapper = operationMapper;
        this.bankAccountService = bankAccountService;
        this.bankAccountRepository = bankAccountRepository;
    }

    /**
     * Creates a new operation.
     *
     * @param operationDTO the operation to create (its id must be null, the controller checks that).
     * @return the saved operation, with its new id.
     * @throws BankAccountAccessException if a regular user gave no bank account, or a bank account that is not theirs.
     */
    public OperationDTO create(OperationDTO operationDTO) {
        LOG.debug("Request to create Operation : {}", operationDTO);
        checkCurrentUserCanUseBankAccount(operationDTO, true);
        Operation operation = operationMapper.toEntity(operationDTO);
        linkStoredBankAccount(operation, operationDTO.getBankAccount());
        Operation savedOperation = operationRepository.save(operation);
        return operationMapper.toDto(savedOperation);
    }

    /**
     * Replaces every field of an existing operation (HTTP PUT).
     *
     * @param operationDTO the new state of the operation; its id says which operation to change.
     * @return the saved operation, or empty if the operation does not exist or is on someone else's account.
     * @throws BankAccountAccessException if a regular user tries to move the operation to an account that is not theirs.
     */
    public Optional<OperationDTO> update(OperationDTO operationDTO) {
        LOG.debug("Request to update Operation : {}", operationDTO);
        if (findAccessibleOperation(operationDTO.getId()).isEmpty()) {
            return Optional.empty();
        }
        checkCurrentUserCanUseBankAccount(operationDTO, true);

        Operation operation = operationMapper.toEntity(operationDTO);
        linkStoredBankAccount(operation, operationDTO.getBankAccount());
        Operation savedOperation = operationRepository.save(operation);
        return Optional.of(operationMapper.toDto(savedOperation));
    }

    /**
     * Changes only the fields that are not null in the request (HTTP PATCH).
     *
     * @param operationDTO the fields to change; its id says which operation to change.
     * @return the saved operation, or empty if the operation does not exist or is on someone else's account.
     * @throws BankAccountAccessException if a regular user tries to move the operation to an account that is not theirs.
     */
    public Optional<OperationDTO> partialUpdate(OperationDTO operationDTO) {
        LOG.debug("Request to partially update Operation : {}", operationDTO);
        Optional<Operation> existingOperation = findAccessibleOperation(operationDTO.getId());
        if (existingOperation.isEmpty()) {
            return Optional.empty();
        }
        // In a PATCH the bank account is optional: no account in the request means "keep the current one".
        checkCurrentUserCanUseBankAccount(operationDTO, false);

        Operation operation = existingOperation.orElseThrow();
        // The mapper copies the plain fields only; the bank account link is changed here, and only when one was sent.
        operationMapper.partialUpdate(operation, operationDTO);
        BankAccountDTO requestedAccount = operationDTO.getBankAccount();
        if (requestedAccount != null && requestedAccount.getId() != null) {
            linkStoredBankAccount(operation, requestedAccount);
        }
        Operation savedOperation = operationRepository.save(operation);
        return Optional.of(operationMapper.toDto(savedOperation));
    }

    /**
     * Lists operations one page at a time: every operation for an admin, only operations on their own accounts for anyone
     * else.
     *
     * @param pageable which page, page size and sort order.
     * @param eagerload for admins, load the bank account and labels of each operation together with the page.
     * @return one page of operations.
     */
    @Transactional(readOnly = true)
    public Page<OperationDTO> findAll(Pageable pageable, boolean eagerload) {
        LOG.debug("Request to get a page of Operations");
        Page<Operation> page;
        if (!isCurrentUserAdmin()) {
            // The owner filter is part of the SQL query, so other users' rows are never loaded.
            String currentLogin = SecurityUtils.getCurrentUserLogin().orElse("");
            page = operationRepository.findAllWithEagerRelationshipsByOwnerLogin(currentLogin, pageable);
        } else if (eagerload) {
            page = operationRepository.findAllWithEagerRelationships(pageable);
        } else {
            page = operationRepository.findAll(pageable);
        }
        return page.map(operationMapper::toDto);
    }

    /**
     * Gets one operation.
     *
     * @param id the id of the operation.
     * @return the operation, or empty if it does not exist or is on someone else's account.
     */
    @Transactional(readOnly = true)
    public Optional<OperationDTO> findOne(Long id) {
        LOG.debug("Request to get Operation : {}", id);
        Optional<Operation> operation = findAccessibleOperation(id);
        if (operation.isEmpty()) {
            return Optional.empty();
        }
        return Optional.of(operationMapper.toDto(operation.orElseThrow()));
    }

    /**
     * Deletes an operation.
     *
     * @param id the id of the operation.
     * @return {@code false} if a regular user asked to delete an operation that does not exist or is on someone else's
     * account (nothing is deleted then), {@code true} otherwise.
     */
    public boolean delete(Long id) {
        LOG.debug("Request to delete Operation : {}", id);
        if (!isCurrentUserAdmin() && findAccessibleOperation(id).isEmpty()) {
            return false;
        }
        operationRepository.deleteById(id);
        return true;
    }

    /** Loads an operation the current user may access: any operation for admins, only those on their own accounts otherwise. */
    private Optional<Operation> findAccessibleOperation(Long id) {
        Optional<Operation> operation = operationRepository.findOneWithEagerRelationships(id);
        if (operation.isEmpty()) {
            return Optional.empty();
        }
        if (isCurrentUserAdmin()) {
            return operation;
        }
        BankAccount bankAccount = operation.orElseThrow().getBankAccount();
        if (bankAccount != null && bankAccountService.isOwnedByCurrentUser(bankAccount)) {
            return operation;
        }
        // Operation on someone else's account: answer as if it did not exist.
        return Optional.empty();
    }

    /**
     * A regular user may only book an operation on a bank account they own. Without this check a user could add
     * operations to another customer's account just by sending that account's id.
     *
     * @param operationDTO the operation from the request.
     * @param bankAccountRequired {@code true} for POST and PUT (the account must be given), {@code false} for PATCH.
     * @throws BankAccountAccessException if the rule is broken.
     */
    private void checkCurrentUserCanUseBankAccount(OperationDTO operationDTO, boolean bankAccountRequired) {
        if (isCurrentUserAdmin()) {
            return;
        }
        BankAccountDTO targetAccount = operationDTO.getBankAccount();
        if (targetAccount == null || targetAccount.getId() == null) {
            if (bankAccountRequired) {
                throw new BankAccountAccessException("A bank account is required", "bankaccountrequired");
            }
            return;
        }
        if (bankAccountService.findAccessibleAccount(targetAccount.getId()).isEmpty()) {
            throw new BankAccountAccessException("Bank account not found", "bankaccountnotfound");
        }
    }

    /**
     * Points the operation at the stored bank account row with the requested id (or at no account when none was asked
     * for).
     * <p>
     * The request only carries the account id (and maybe its name). Copying those request fields onto an account object
     * would either overwrite the stored account or, since accounts have a {@code version} column, look like a stale copy
     * to Hibernate. A reference to the stored row only sets the {@code bank_account_id} foreign key and leaves the
     * account itself untouched.
     */
    private void linkStoredBankAccount(Operation operation, BankAccountDTO requestedAccount) {
        if (requestedAccount == null || requestedAccount.getId() == null) {
            operation.setBankAccount(null);
            return;
        }
        BankAccount storedAccount = bankAccountRepository.getReferenceById(requestedAccount.getId());
        operation.setBankAccount(storedAccount);
    }

    private static boolean isCurrentUserAdmin() {
        return SecurityUtils.hasCurrentUserThisAuthority(AuthoritiesConstants.ADMIN);
    }
}
