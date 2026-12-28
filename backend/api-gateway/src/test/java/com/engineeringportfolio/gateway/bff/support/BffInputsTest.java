package com.engineeringportfolio.gateway.bff.support;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class BffInputsTest {

    @Test
    void localeDefaultsToFrenchAndAcceptsOnlyFrOrEn() {
        assertThat(BffInputs.locale(null)).isEqualTo("fr");
        assertThat(BffInputs.locale("  ")).isEqualTo("fr");
        assertThat(BffInputs.locale("FR")).isEqualTo("fr");
        assertThat(BffInputs.locale(" en ")).isEqualTo("en");

        assertThatThrownBy(() -> BffInputs.locale("de"))
                .isInstanceOf(InvalidGraphQlInputException.class)
                .hasMessageContaining("locale");
    }

    @Test
    void slugAcceptsSafeIdentifiersAndRejectsInjection() {
        assertThat(BffInputs.slug("my-project_1")).isEqualTo("my-project_1");
        assertThat(BffInputs.slug("A")).isEqualTo("A");

        assertThatThrownBy(() -> BffInputs.slug(null)).isInstanceOf(InvalidGraphQlInputException.class);
        assertThatThrownBy(() -> BffInputs.slug("")).isInstanceOf(InvalidGraphQlInputException.class);
        assertThatThrownBy(() -> BffInputs.slug("../etc/passwd")).isInstanceOf(InvalidGraphQlInputException.class);
        assertThatThrownBy(() -> BffInputs.slug("slug with space")).isInstanceOf(InvalidGraphQlInputException.class);
        assertThatThrownBy(() -> BffInputs.slug("a".repeat(101))).isInstanceOf(InvalidGraphQlInputException.class);
        assertThatThrownBy(() -> BffInputs.slug("slug\r\nX-Injected: 1"))
                .isInstanceOf(InvalidGraphQlInputException.class);
    }

    @Test
    void filterIsOptionalAndRejectsHeaderOrPathInjection() {
        assertThat(BffInputs.filter(null, "category")).isNull();
        assertThat(BffInputs.filter("   ", "category")).isNull();
        assertThat(BffInputs.filter(" Cloud & DevOps ", "category")).isEqualTo("Cloud & DevOps");
        assertThat(BffInputs.filter("C++", "tag")).isEqualTo("C++");

        assertThatThrownBy(() -> BffInputs.filter("bad\nvalue", "tag"))
                .isInstanceOf(InvalidGraphQlInputException.class)
                .hasMessageContaining("tag");
        assertThatThrownBy(() -> BffInputs.filter("a".repeat(51), "category"))
                .isInstanceOf(InvalidGraphQlInputException.class);
    }

    @Test
    void pageAndSizeAreBounded() {
        assertThat(BffInputs.page(null, 0)).isZero();
        assertThat(BffInputs.page(0, 0)).isZero();
        assertThat(BffInputs.page(BffInputs.MAX_PAGE_INDEX, 0)).isEqualTo(BffInputs.MAX_PAGE_INDEX);
        assertThatThrownBy(() -> BffInputs.page(-1, 0)).isInstanceOf(InvalidGraphQlInputException.class);
        assertThatThrownBy(() -> BffInputs.page(BffInputs.MAX_PAGE_INDEX + 1, 0))
                .isInstanceOf(InvalidGraphQlInputException.class);

        assertThat(BffInputs.size(null, 12)).isEqualTo(12);
        assertThat(BffInputs.size(1, 12)).isEqualTo(1);
        assertThat(BffInputs.size(BffInputs.MAX_PAGE_SIZE, 12)).isEqualTo(50);
        assertThatThrownBy(() -> BffInputs.size(0, 12)).isInstanceOf(InvalidGraphQlInputException.class);
        assertThatThrownBy(() -> BffInputs.size(BffInputs.MAX_PAGE_SIZE + 1, 12))
                .isInstanceOf(InvalidGraphQlInputException.class);
    }
}
