package io.github.jhipster.sample.service;

/**
 * Thrown by the service layer when a bank account rule is broken: the current user may not use the bank account named in
 * the request, no bank account was given where one is required, or the logged-in user no longer exists.
 *
 * <p>The service layer must not depend on the web layer (see {@code TechnicalStructureTest}), so it cannot throw the
 * REST error classes itself. The REST controllers catch this exception and turn it into a {@code 400 Bad Request} that
 * carries the same {@link #getErrorKey() error key}.
 */
public class BankAccountAccessException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    private final String errorKey;

    public BankAccountAccessException(String message, String errorKey) {
        super(message);
        this.errorKey = errorKey;
    }

    /** Short machine readable code sent back to the client, for example {@code bankaccountnotfound}. */
    public String getErrorKey() {
        return errorKey;
    }
}
