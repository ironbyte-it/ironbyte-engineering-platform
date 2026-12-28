package com.engineeringportfolio.gateway.bff.config;

import graphql.ExecutionInput;
import graphql.GraphQL;
import graphql.GraphQLError;
import graphql.execution.AbortExecutionException;
import graphql.execution.ExecutionContext;
import graphql.execution.instrumentation.parameters.InstrumentationExecuteOperationParameters;
import graphql.language.Document;
import graphql.parser.Parser;
import graphql.schema.idl.RuntimeWiring;
import graphql.schema.idl.SchemaGenerator;
import graphql.schema.idl.SchemaParser;
import graphql.schema.idl.TypeDefinitionRegistry;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class IntrospectionGuardInstrumentationTest {

    private static Document parse(String query) {
        return new Parser().parseDocument(query);
    }

    @Test
    void containsIntrospectionDetectsSchemaAndTypeFields() {
        assertThat(IntrospectionGuardInstrumentation.containsIntrospection(
                parse("{ __schema { types { name } } }"))).isTrue();
        assertThat(IntrospectionGuardInstrumentation.containsIntrospection(
                parse("{ __type(name: \"Query\") { name } }"))).isTrue();
        assertThat(IntrospectionGuardInstrumentation.containsIntrospection(
                parse("{ profile { __schema { queryType { name } } } }"))).isTrue();
    }

    @Test
    void containsIntrospectionAllowsTypenameAndNormalQueries() {
        assertThat(IntrospectionGuardInstrumentation.containsIntrospection(
                parse("{ __typename }"))).isFalse();
        assertThat(IntrospectionGuardInstrumentation.containsIntrospection(
                parse("{ profile { firstName ... on Profile { lastName } } }"))).isFalse();
        assertThat(IntrospectionGuardInstrumentation.containsIntrospection(null)).isFalse();
    }

    @Test
    void containsIntrospectionDetectsIntrospectionInsideFragments() {
        String namedFragment = """
                query SchemaPeek {
                  ...SchemaFields
                }
                fragment SchemaFields on Query {
                  __schema { queryType { name } }
                }
                """;
        String inlineFragment = """
                query {
                  ... on Query {
                    __type(name: "Query") { name }
                  }
                }
                """;

        assertThat(IntrospectionGuardInstrumentation.containsIntrospection(parse(namedFragment))).isTrue();
        assertThat(IntrospectionGuardInstrumentation.containsIntrospection(parse(inlineFragment))).isTrue();
    }

    @Test
    void disabledGuardAbortsIntrospectionWithTypedError() {
        IntrospectionGuardInstrumentation guard = new IntrospectionGuardInstrumentation(false);
        InstrumentationExecuteOperationParameters parameters = parametersFor("{ __schema { types { name } } }");

        assertThatThrownBy(() -> guard.beginExecuteOperation(parameters, null))
                .isInstanceOf(AbortExecutionException.class)
                .satisfies(ex -> {
                    AbortExecutionException abort = (AbortExecutionException) ex;
                    List<GraphQLError> errors = abort.getUnderlyingErrors();
                    assertThat(errors).hasSize(1);
                    assertThat(errors.get(0).getMessage()).contains("introspection is disabled");
                    assertThat(errors.get(0).getExtensions()).containsEntry(
                            "code", IntrospectionGuardInstrumentation.ERROR_CODE);
                });
    }

    @Test
    void disabledGuardLetsNormalQueriesThrough() {
        IntrospectionGuardInstrumentation guard = new IntrospectionGuardInstrumentation(false);
        InstrumentationExecuteOperationParameters parameters = parametersFor("{ __typename }");

        assertThatCode(() -> guard.beginExecuteOperation(parameters, null)).doesNotThrowAnyException();
    }

    @Test
    void enabledGuardAllowsIntrospection() {
        IntrospectionGuardInstrumentation guard = new IntrospectionGuardInstrumentation(true);
        InstrumentationExecuteOperationParameters parameters = parametersFor("{ __schema { types { name } } }");

        assertThatCode(() -> guard.beginExecuteOperation(parameters, null)).doesNotThrowAnyException();
    }

    @Test
    void instrumentationRunsInsideRealGraphQlEngineWithTypedError() {
        String sdl = """
                type Query { hello: String }
                """;
        TypeDefinitionRegistry registry = new SchemaParser().parse(sdl);
        var schema = new SchemaGenerator().makeExecutableSchema(registry,
                RuntimeWiring.newRuntimeWiring()
                        .type("Query", builder -> builder.dataFetcher("hello", env -> "world"))
                        .build());
        GraphQL graphQL = GraphQL.newGraphQL(schema)
                .instrumentation(new IntrospectionGuardInstrumentation(false))
                .build();

        var result = graphQL.execute(ExecutionInput.newExecutionInput()
                .query("{ __schema { types { name } } }")
                .build());

        assertThat(result.getErrors()).hasSize(1);
        assertThat(result.getErrors().get(0).getExtensions())
                .containsEntry("code", IntrospectionGuardInstrumentation.ERROR_CODE);
        Object data = result.getData();
        assertThat(data).isNull();
    }

    private static InstrumentationExecuteOperationParameters parametersFor(String query) {
        ExecutionContext context = mock(ExecutionContext.class);
        when(context.getDocument()).thenReturn(parse(query));
        InstrumentationExecuteOperationParameters parameters = mock(InstrumentationExecuteOperationParameters.class);
        when(parameters.getExecutionContext()).thenReturn(context);
        return parameters;
    }
}
