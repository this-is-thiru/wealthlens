package com.thiru.wealthlens.testsupport;

import org.mockito.ArgumentMatchers;
import org.springframework.data.jpa.domain.Specification;

/** Matches any selection in a simulated repository; which rows a selection takes is tested against the database. */
public final class AnySpecification {

    private AnySpecification() {
    }

    public static <T> Specification<T> anySpecification() {
        return ArgumentMatchers.any();
    }
}
