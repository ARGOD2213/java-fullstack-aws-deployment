package io.github.jhipster.sample.web.rest;

import io.github.jhipster.sample.service.BankAccountAccessException;
import io.github.jhipster.sample.service.OperationService;
import io.github.jhipster.sample.service.dto.OperationDTO;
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
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;
import tech.jhipster.web.util.HeaderUtil;
import tech.jhipster.web.util.PaginationUtil;
import tech.jhipster.web.util.ResponseUtil;

/**
 * REST controller for managing {@link io.github.jhipster.sample.domain.Operation}.
 *
 * <p>This class only deals with HTTP: it checks the request, calls {@link OperationService} and builds the response.
 * The ownership rule (an operation belongs to the owner of its bank account) and the transactions are in the service.
 */
@RestController
@RequestMapping("/api/operations")
public class OperationResource {

    private static final Logger LOG = LoggerFactory.getLogger(OperationResource.class);

    private static final String ENTITY_NAME = "operation";

    @Value("${jhipster.clientApp.name:jhipsterSampleApplicationReact}")
    private String applicationName;

    private final OperationService operationService;

    public OperationResource(OperationService operationService) {
        this.operationService = operationService;
    }

    /**
     * {@code POST  /operations} : Create a new operation.
     *
     * @param operationDTO the operationDTO to create.
     * @return the {@link ResponseEntity} with status {@code 201 (Created)} and with body the new operationDTO,
     * or with status {@code 400 (Bad Request)} if the operation has already an ID or its bank account may not be used.
     * @throws URISyntaxException if the Location URI syntax is incorrect.
     */
    @PostMapping("")
    public ResponseEntity<OperationDTO> createOperation(@Valid @RequestBody OperationDTO operationDTO) throws URISyntaxException {
        LOG.debug("REST request to save Operation : {}", operationDTO);
        if (operationDTO.getId() != null) {
            throw new BadRequestAlertException("A new operation cannot already have an ID", ENTITY_NAME, "idexists");
        }

        OperationDTO createdOperation;
        try {
            createdOperation = operationService.create(operationDTO);
        } catch (BankAccountAccessException e) {
            throw new BadRequestAlertException(e.getMessage(), ENTITY_NAME, e.getErrorKey());
        }

        return ResponseEntity.created(new URI("/api/operations/" + createdOperation.getId()))
            .headers(HeaderUtil.createEntityCreationAlert(applicationName, true, ENTITY_NAME, createdOperation.getId().toString()))
            .body(createdOperation);
    }

    /**
     * {@code PUT  /operations/:id} : Updates an existing operation.
     *
     * @param id the id of the operationDTO to save.
     * @param operationDTO the operationDTO to update.
     * @return the {@link ResponseEntity} with status {@code 200 (OK)} and with body the updated operationDTO,
     * or with status {@code 400 (Bad Request)} if the operationDTO is not valid, does not exist, is on someone else's
     * account or is being moved to an account the caller may not use.
     */
    @PutMapping("/{id}")
    public ResponseEntity<OperationDTO> updateOperation(
        @PathVariable(value = "id", required = false) final Long id,
        @Valid @RequestBody OperationDTO operationDTO
    ) {
        LOG.debug("REST request to update Operation : {}, {}", id, operationDTO);
        checkIdInPathMatchesBody(id, operationDTO);

        Optional<OperationDTO> updatedOperation;
        try {
            updatedOperation = operationService.update(operationDTO);
        } catch (BankAccountAccessException e) {
            throw new BadRequestAlertException(e.getMessage(), ENTITY_NAME, e.getErrorKey());
        }
        if (updatedOperation.isEmpty()) {
            throw new BadRequestAlertException("Entity not found", ENTITY_NAME, "idnotfound");
        }

        return ResponseEntity.ok()
            .headers(
                HeaderUtil.createEntityUpdateAlert(applicationName, true, ENTITY_NAME, updatedOperation.orElseThrow().getId().toString())
            )
            .body(updatedOperation.orElseThrow());
    }

    /**
     * {@code PATCH  /operations/:id} : Partial updates given fields of an existing operation, field will ignore if it is null
     *
     * @param id the id of the operationDTO to save.
     * @param operationDTO the operationDTO to update.
     * @return the {@link ResponseEntity} with status {@code 200 (OK)} and with body the updated operationDTO,
     * or with status {@code 400 (Bad Request)} if the operationDTO is not valid, does not exist, is on someone else's
     * account or is being moved to an account the caller may not use.
     */
    @PatchMapping(value = "/{id}", consumes = { "application/json", "application/merge-patch+json" })
    public ResponseEntity<OperationDTO> partialUpdateOperation(
        @PathVariable(value = "id", required = false) final Long id,
        @NotNull @RequestBody OperationDTO operationDTO
    ) {
        LOG.debug("REST request to partial update Operation partially : {}, {}", id, operationDTO);
        checkIdInPathMatchesBody(id, operationDTO);

        Optional<OperationDTO> updatedOperation;
        try {
            updatedOperation = operationService.partialUpdate(operationDTO);
        } catch (BankAccountAccessException e) {
            throw new BadRequestAlertException(e.getMessage(), ENTITY_NAME, e.getErrorKey());
        }
        if (updatedOperation.isEmpty()) {
            throw new BadRequestAlertException("Entity not found", ENTITY_NAME, "idnotfound");
        }

        return ResponseEntity.ok()
            .headers(HeaderUtil.createEntityUpdateAlert(applicationName, true, ENTITY_NAME, operationDTO.getId().toString()))
            .body(updatedOperation.orElseThrow());
    }

    /**
     * {@code GET  /operations} : get one page of the Operations the current user may see.
     *
     * @param pageable the pagination information ({@code ?page=0&size=20&sort=date,desc}).
     * @param eagerload flag to load the bank account and labels of each operation with the page.
     * @return the {@link ResponseEntity} with status {@code 200 (OK)}, the operations in the body and the paging
     * information in the {@code Link} and {@code X-Total-Count} headers.
     */
    @GetMapping("")
    public ResponseEntity<List<OperationDTO>> getAllOperations(
        @org.springdoc.core.annotations.ParameterObject Pageable pageable,
        @RequestParam(name = "eagerload", required = false, defaultValue = "true") boolean eagerload
    ) {
        LOG.debug("REST request to get a page of Operations");
        Page<OperationDTO> page = operationService.findAll(pageable, eagerload);
        HttpHeaders headers = PaginationUtil.generatePaginationHttpHeaders(ServletUriComponentsBuilder.fromCurrentRequest(), page);
        return ResponseEntity.ok().headers(headers).body(page.getContent());
    }

    /**
     * {@code GET  /operations/:id} : get the "id" operation.
     *
     * @param id the id of the operationDTO to retrieve.
     * @return the {@link ResponseEntity} with status {@code 200 (OK)} and with body the operationDTO,
     * or with status {@code 404 (Not Found)} if it does not exist or is on someone else's account.
     */
    @GetMapping("/{id}")
    public ResponseEntity<OperationDTO> getOperation(@PathVariable("id") Long id) {
        LOG.debug("REST request to get Operation : {}", id);
        Optional<OperationDTO> operationDTO = operationService.findOne(id);
        return ResponseUtil.wrapOrNotFound(operationDTO);
    }

    /**
     * {@code DELETE  /operations/:id} : delete the "id" operation.
     *
     * @param id the id of the operationDTO to delete.
     * @return the {@link ResponseEntity} with status {@code 204 (NO_CONTENT)},
     * or {@code 404 (Not Found)} if a regular user asks to delete an operation on someone else's account.
     */
    @DeleteMapping("/{id}")
    public ResponseEntity<Void> deleteOperation(@PathVariable("id") Long id) {
        LOG.debug("REST request to delete Operation : {}", id);
        boolean deleted = operationService.delete(id);
        if (!deleted) {
            return ResponseEntity.notFound().build();
        }
        return ResponseEntity.noContent()
            .headers(HeaderUtil.createEntityDeletionAlert(applicationName, true, ENTITY_NAME, id.toString()))
            .build();
    }

    /** PUT and PATCH must name the same operation in the URL and in the body. */
    private static void checkIdInPathMatchesBody(Long idInPath, OperationDTO operationDTO) {
        if (operationDTO.getId() == null) {
            throw new BadRequestAlertException("Invalid id", ENTITY_NAME, "idnull");
        }
        if (!Objects.equals(idInPath, operationDTO.getId())) {
            throw new BadRequestAlertException("Invalid ID", ENTITY_NAME, "idinvalid");
        }
    }
}
