package io.github.jhipster.sample.web.rest;

import io.github.jhipster.sample.domain.BankAccount;
import io.github.jhipster.sample.domain.Operation;
import io.github.jhipster.sample.repository.BankAccountRepository;
import io.github.jhipster.sample.repository.OperationRepository;
import io.github.jhipster.sample.security.AuthoritiesConstants;
import io.github.jhipster.sample.security.SecurityUtils;
import io.github.jhipster.sample.service.dto.OperationDTO;
import io.github.jhipster.sample.service.mapper.OperationMapper;
import io.github.jhipster.sample.web.rest.errors.BadRequestAlertException;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import java.net.URI;
import java.net.URISyntaxException;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;
import tech.jhipster.web.util.HeaderUtil;
import tech.jhipster.web.util.PaginationUtil;
import tech.jhipster.web.util.ResponseUtil;

/**
 * REST controller for managing {@link io.github.jhipster.sample.domain.Operation}.
 *
 * <p>Ownership rule: an operation belongs to the owner of its bank account. A user with {@code ROLE_ADMIN} can manage
 * every operation; any other user only sees and changes operations on their own accounts and can only book operations
 * against their own accounts. Operations on someone else's account are reported as not found.
 */
@RestController
@RequestMapping("/api/operations")
@Transactional
public class OperationResource {

    private static final Logger LOG = LoggerFactory.getLogger(OperationResource.class);

    private static final String ENTITY_NAME = "operation";

    @Value("${jhipster.clientApp.name:jhipsterSampleApplicationReact}")
    private String applicationName;

    private final OperationRepository operationRepository;

    private final OperationMapper operationMapper;

    private final BankAccountRepository bankAccountRepository;

    public OperationResource(
        OperationRepository operationRepository,
        OperationMapper operationMapper,
        BankAccountRepository bankAccountRepository
    ) {
        this.operationRepository = operationRepository;
        this.operationMapper = operationMapper;
        this.bankAccountRepository = bankAccountRepository;
    }

    private static boolean isAdmin() {
        return SecurityUtils.hasCurrentUserThisAuthority(AuthoritiesConstants.ADMIN);
    }

    private static boolean isOwnedByCurrentUser(BankAccount bankAccount) {
        return (
            bankAccount != null &&
            bankAccount.getUser() != null &&
            SecurityUtils.getCurrentUserLogin()
                .filter(login -> login.equals(bankAccount.getUser().getLogin()))
                .isPresent()
        );
    }

    /** Loads an operation the current user may access: any operation for admins, only those on their own accounts otherwise. */
    private Optional<Operation> findAccessible(Long id) {
        return operationRepository
            .findOneWithEagerRelationships(id)
            .filter(operation -> isAdmin() || isOwnedByCurrentUser(operation.getBankAccount()));
    }

    /** Regular users may only book operations against a bank account they own. */
    private void checkTargetAccount(OperationDTO operationDTO, boolean required) {
        if (isAdmin()) {
            return;
        }
        if (operationDTO.getBankAccount() == null || operationDTO.getBankAccount().getId() == null) {
            if (required) {
                throw new BadRequestAlertException("A bank account is required", ENTITY_NAME, "bankaccountrequired");
            }
            return;
        }
        boolean owned = bankAccountRepository
            .findOneWithEagerRelationships(operationDTO.getBankAccount().getId())
            .filter(OperationResource::isOwnedByCurrentUser)
            .isPresent();
        if (!owned) {
            throw new BadRequestAlertException("Bank account not found", ENTITY_NAME, "bankaccountnotfound");
        }
    }

    /**
     * {@code POST  /operations} : Create a new operation.
     *
     * @param operationDTO the operationDTO to create.
     * @return the {@link ResponseEntity} with status {@code 201 (Created)} and with body the new operationDTO, or with status {@code 400 (Bad Request)} if the operation has already an ID.
     * @throws URISyntaxException if the Location URI syntax is incorrect.
     */
    @PostMapping("")
    public ResponseEntity<OperationDTO> createOperation(@Valid @RequestBody OperationDTO operationDTO) throws URISyntaxException {
        LOG.debug("REST request to save Operation : {}", operationDTO);
        if (operationDTO.getId() != null) {
            throw new BadRequestAlertException("A new operation cannot already have an ID", ENTITY_NAME, "idexists");
        }
        checkTargetAccount(operationDTO, true);
        Operation operation = operationMapper.toEntity(operationDTO);
        operation = operationRepository.save(operation);
        operationDTO = operationMapper.toDto(operation);
        return ResponseEntity.created(new URI("/api/operations/" + operationDTO.getId()))
            .headers(HeaderUtil.createEntityCreationAlert(applicationName, true, ENTITY_NAME, operationDTO.getId().toString()))
            .body(operationDTO);
    }

    /**
     * {@code PUT  /operations/:id} : Updates an existing operation.
     *
     * @param id the id of the operationDTO to save.
     * @param operationDTO the operationDTO to update.
     * @return the {@link ResponseEntity} with status {@code 200 (OK)} and with body the updated operationDTO,
     * or with status {@code 400 (Bad Request)} if the operationDTO is not valid,
     * or with status {@code 500 (Internal Server Error)} if the operationDTO couldn't be updated.
     * @throws URISyntaxException if the Location URI syntax is incorrect.
     */
    @PutMapping("/{id}")
    public ResponseEntity<OperationDTO> updateOperation(
        @PathVariable(value = "id", required = false) final Long id,
        @Valid @RequestBody OperationDTO operationDTO
    ) throws URISyntaxException {
        LOG.debug("REST request to update Operation : {}, {}", id, operationDTO);
        if (operationDTO.getId() == null) {
            throw new BadRequestAlertException("Invalid id", ENTITY_NAME, "idnull");
        }
        if (!Objects.equals(id, operationDTO.getId())) {
            throw new BadRequestAlertException("Invalid ID", ENTITY_NAME, "idinvalid");
        }

        if (findAccessible(id).isEmpty()) {
            throw new BadRequestAlertException("Entity not found", ENTITY_NAME, "idnotfound");
        }
        checkTargetAccount(operationDTO, true);

        Operation operation = operationMapper.toEntity(operationDTO);
        operation = operationRepository.save(operation);
        operationDTO = operationMapper.toDto(operation);
        return ResponseEntity.ok()
            .headers(HeaderUtil.createEntityUpdateAlert(applicationName, true, ENTITY_NAME, operationDTO.getId().toString()))
            .body(operationDTO);
    }

    /**
     * {@code PATCH  /operations/:id} : Partial updates given fields of an existing operation, field will ignore if it is null
     *
     * @param id the id of the operationDTO to save.
     * @param operationDTO the operationDTO to update.
     * @return the {@link ResponseEntity} with status {@code 200 (OK)} and with body the updated operationDTO,
     * or with status {@code 400 (Bad Request)} if the operationDTO is not valid,
     * or with status {@code 404 (Not Found)} if the operationDTO is not found,
     * or with status {@code 500 (Internal Server Error)} if the operationDTO couldn't be updated.
     * @throws URISyntaxException if the Location URI syntax is incorrect.
     */
    @PatchMapping(value = "/{id}", consumes = { "application/json", "application/merge-patch+json" })
    public ResponseEntity<OperationDTO> partialUpdateOperation(
        @PathVariable(value = "id", required = false) final Long id,
        @NotNull @RequestBody OperationDTO operationDTO
    ) throws URISyntaxException {
        LOG.debug("REST request to partial update Operation partially : {}, {}", id, operationDTO);
        if (operationDTO.getId() == null) {
            throw new BadRequestAlertException("Invalid id", ENTITY_NAME, "idnull");
        }
        if (!Objects.equals(id, operationDTO.getId())) {
            throw new BadRequestAlertException("Invalid ID", ENTITY_NAME, "idinvalid");
        }

        Optional<Operation> accessible = findAccessible(id);
        if (accessible.isEmpty()) {
            throw new BadRequestAlertException("Entity not found", ENTITY_NAME, "idnotfound");
        }
        checkTargetAccount(operationDTO, false);

        Optional<OperationDTO> result = accessible
            .map(existingOperation -> {
                operationMapper.partialUpdate(existingOperation, operationDTO);

                return existingOperation;
            })
            .map(operationRepository::save)
            .map(operationMapper::toDto);

        return ResponseUtil.wrapOrNotFound(
            result,
            HeaderUtil.createEntityUpdateAlert(applicationName, true, ENTITY_NAME, operationDTO.getId().toString())
        );
    }

    /**
     * {@code GET  /operations} : get all the Operations.
     *
     * @param pageable the pagination information.
     * @param eagerload flag to eager load entities from relationships (This is applicable for many-to-many).
     * @return the {@link ResponseEntity} with status {@code 200 (OK)} and the list of Operations in body.
     */
    @GetMapping("")
    public ResponseEntity<List<OperationDTO>> getAllOperations(
        @org.springdoc.core.annotations.ParameterObject Pageable pageable,
        @RequestParam(name = "eagerload", required = false, defaultValue = "true") boolean eagerload
    ) {
        LOG.debug("REST request to get a page of Operations");
        Page<OperationDTO> page;
        if (!isAdmin()) {
            String login = SecurityUtils.getCurrentUserLogin().orElse("");
            page = operationRepository.findAllWithEagerRelationshipsByOwnerLogin(login, pageable).map(operationMapper::toDto);
        } else if (eagerload) {
            page = operationRepository.findAllWithEagerRelationships(pageable).map(operationMapper::toDto);
        } else {
            page = operationRepository.findAll(pageable).map(operationMapper::toDto);
        }
        HttpHeaders headers = PaginationUtil.generatePaginationHttpHeaders(ServletUriComponentsBuilder.fromCurrentRequest(), page);
        return ResponseEntity.ok().headers(headers).body(page.getContent());
    }

    /**
     * {@code GET  /operations/:id} : get the "id" operation.
     *
     * @param id the id of the operationDTO to retrieve.
     * @return the {@link ResponseEntity} with status {@code 200 (OK)} and with body the operationDTO, or with status {@code 404 (Not Found)}.
     */
    @GetMapping("/{id}")
    public ResponseEntity<OperationDTO> getOperation(@PathVariable("id") Long id) {
        LOG.debug("REST request to get Operation : {}", id);
        Optional<OperationDTO> operationDTO = findAccessible(id).map(operationMapper::toDto);
        return ResponseUtil.wrapOrNotFound(operationDTO);
    }

    /**
     * {@code DELETE  /operations/:id} : delete the "id" operation.
     *
     * @param id the id of the operationDTO to delete.
     * @return the {@link ResponseEntity} with status {@code 204 (NO_CONTENT)}.
     */
    @DeleteMapping("/{id}")
    public ResponseEntity<Void> deleteOperation(@PathVariable("id") Long id) {
        LOG.debug("REST request to delete Operation : {}", id);
        if (!isAdmin() && findAccessible(id).isEmpty()) {
            return ResponseEntity.notFound().build();
        }
        operationRepository.deleteById(id);
        return ResponseEntity.noContent()
            .headers(HeaderUtil.createEntityDeletionAlert(applicationName, true, ENTITY_NAME, id.toString()))
            .build();
    }
}
