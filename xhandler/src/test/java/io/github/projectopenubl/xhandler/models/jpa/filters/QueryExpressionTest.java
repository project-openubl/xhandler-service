package io.github.projectopenubl.xhandler.models.jpa.filters;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import io.github.projectopenubl.xhandler.resources.exceptions.ApiException;
import org.junit.jupiter.api.Test;

/** pulpcore's {@code q} grammar: NOT > AND > OR, parentheses, quoted values, complexity ≤ 8. */
class QueryExpressionTest {

    private static String sql(String q) {
        return QueryExpression.toSql(q, (k, v) -> k + "=" + v);
    }

    private static String error(String q) {
        return assertThrows(ApiException.class, () -> sql(q)).getMessage();
    }

    @Test
    void operators_bind_as_pulps() {
        assertEquals("a=1", sql("a=1"));
        assertEquals("(a=1 OR (b=2 AND NOT (c=3)))", sql("a=1 OR b=2 AND NOT c=3"));
        assertEquals("((a=1 OR b=2) AND c=3)", sql("(a=1 OR b=2) AND c=3"));
        assertEquals("name__in=x,y", sql("name__in=x,y"));
        assertEquals("label=tier=gold", sql("label=\"tier=gold\""));
        assertEquals("label=con espacio", sql("label='con espacio'"));
    }

    @Test
    void syntax_errors_and_complexity_are_400s_on_q() {
        assertEquals("Error de sintaxis en la expresión.", error("a="));
        assertEquals("Error de sintaxis en la expresión.", error("a=1 AND"));
        assertEquals("Error de sintaxis en la expresión.", error("(a=1"));
        assertEquals("Error de sintaxis en la expresión.", error("1a=2"));
        assertEquals("No puede usar 'q' en un filtro complejo.", error("q=x"));
        assertEquals("Un filtro de orden no se puede usar en un filtro complejo.", error("ordering=name"));
        // 4 terms joined by OR: 4 + 1 = 5; 8 terms: 9 > 8
        sql("a=1 OR b=2 OR c=3 OR d=4");
        assertEquals("La expresión del filtro supera la complejidad permitida.", error("a=1 OR b=2 OR c=3 OR d=4 OR e=5 OR f=6 OR g=7 OR h=8"));
    }
}
