package io.github.projectopenubl.xhandler.models.jpa.filters;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import org.junit.jupiter.api.Test;

/** pulp's LabelFilter terms, parsed without a backtracking regex. */
class FiltersTest {

    @Test
    void label_terms_parse_as_pulps() {
        assertEquals(new Filters.LabelTerm(false, "env", null, ""), Filters.labelTerm("env"));
        assertEquals(new Filters.LabelTerm(true, "env", null, ""), Filters.labelTerm("!env"));
        assertEquals(new Filters.LabelTerm(false, "env", "=", "prod"), Filters.labelTerm("env=prod"));
        assertEquals(new Filters.LabelTerm(false, "env", "!=", "prod"), Filters.labelTerm("env!=prod"));
        assertEquals(new Filters.LabelTerm(false, "env", "~", "PRO"), Filters.labelTerm("env~PRO"));
        assertEquals(new Filters.LabelTerm(false, "my key.v-1", "=", "a=b"), Filters.labelTerm("my key.v-1=a=b"));
        assertEquals(new Filters.LabelTerm(false, "k", "=", ""), Filters.labelTerm("k="));
    }

    @Test
    void bad_label_terms_are_refused() {
        assertNull(Filters.labelTerm(""));
        assertNull(Filters.labelTerm("!"));
        assertNull(Filters.labelTerm("=value"));
        assertNull(Filters.labelTerm("k!v"));
        assertNull(Filters.labelTerm("k(v)"));
    }
}
