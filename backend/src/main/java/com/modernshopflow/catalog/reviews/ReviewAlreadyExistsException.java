package com.modernshopflow.catalog.reviews;

/** The same purchased order item cannot be reviewed twice. */
public class ReviewAlreadyExistsException extends RuntimeException {
    public ReviewAlreadyExistsException() { super("Order item has already been reviewed"); }
}
