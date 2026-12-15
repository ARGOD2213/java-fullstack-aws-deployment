package io.github.jhipster.sample.repository;

import io.github.jhipster.sample.domain.Operation;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;

/**
 * Loads the {@code labels} of operations in a second query.
 *
 * <p>Why a second query: the labels are a many-to-many "bag" (a collection without order or index). Hibernate cannot
 * fetch-join a bag together with pagination in one query without loading every row into memory, and two bags in one
 * query fail with {@code MultipleBagFetchException}. So the repository first loads the page of operations (with their
 * bank account), and this class then loads the labels of exactly those operations with one extra query.
 * See https://vladmihalcea.com/hibernate-multiplebagfetchexception/
 */
public class OperationRepositoryWithBagRelationshipsImpl implements OperationRepositoryWithBagRelationships {

    private static final String ID_PARAMETER = "id";
    private static final String OPERATIONS_PARAMETER = "operations";

    @PersistenceContext
    private EntityManager entityManager;

    @Override
    public Optional<Operation> fetchBagRelationships(Optional<Operation> operation) {
        if (operation.isEmpty()) {
            return Optional.empty();
        }
        return Optional.of(fetchLabels(operation.orElseThrow()));
    }

    @Override
    public Page<Operation> fetchBagRelationships(Page<Operation> operations) {
        List<Operation> operationsWithLabels = fetchBagRelationships(operations.getContent());
        return new PageImpl<>(operationsWithLabels, operations.getPageable(), operations.getTotalElements());
    }

    @Override
    public List<Operation> fetchBagRelationships(List<Operation> operations) {
        if (operations == null) {
            return List.of();
        }
        return fetchLabels(operations);
    }

    Operation fetchLabels(Operation operation) {
        return entityManager
            .createQuery(
                "select operation from Operation operation left join fetch operation.labels where operation.id = :id",
                Operation.class
            )
            .setParameter(ID_PARAMETER, operation.getId())
            .getSingleResult();
    }

    List<Operation> fetchLabels(List<Operation> operations) {
        // Remember the position of each operation, because the "in" query below does not keep the page's sort order.
        Map<Long, Integer> positionById = new HashMap<>();
        for (int position = 0; position < operations.size(); position++) {
            positionById.put(operations.get(position).getId(), position);
        }

        List<Operation> operationsWithLabels = new ArrayList<>(
            entityManager
                .createQuery(
                    "select operation from Operation operation left join fetch operation.labels where operation in :operations",
                    Operation.class
                )
                .setParameter(OPERATIONS_PARAMETER, operations)
                .getResultList()
        );

        // Put the operations back in the original page order.
        operationsWithLabels.sort((first, second) -> Integer.compare(positionById.get(first.getId()), positionById.get(second.getId())));
        return operationsWithLabels;
    }
}
