package com.engineeringportfolio.gateway.bff.config;

import graphql.ExecutionResult;
import graphql.GraphQLError;
import graphql.GraphqlErrorBuilder;
import graphql.ErrorType;
import graphql.execution.AbortExecutionException;
import graphql.execution.instrumentation.InstrumentationContext;
import graphql.execution.instrumentation.InstrumentationState;
import graphql.execution.instrumentation.SimpleInstrumentationContext;
import graphql.execution.instrumentation.SimplePerformantInstrumentation;
import graphql.execution.instrumentation.parameters.InstrumentationExecuteOperationParameters;
import graphql.language.Definition;
import graphql.language.Document;
import graphql.language.Field;
import graphql.language.FragmentDefinition;
import graphql.language.InlineFragment;
import graphql.language.OperationDefinition;
import graphql.language.Selection;
import graphql.language.SelectionSet;

import java.util.List;
import java.util.Map;

/**
 * Instrumentation graphql-java qui interdit l'introspection lorsque
 * {@code app.graphql.introspection-enabled=false} (profil prod et tests).
 *
 * <p>Sont bloqués : les champs {@code __schema} et {@code __type}, y compris
 * lorsqu'ils sont référencés via un fragment. {@code __typename} reste autorisé car il
 * est utilisé par les clients GraphQL normaux et n'expose pas le schéma.
 *
 * <p>Le contrôle s'exécute avant l'opération ({@code beginExecuteOperation}) : la requête
 * est rejetée sans aucun accès aux data fetchers, avec une erreur typée
 * {@code extensions.code = INTROSPECTION_DISABLED}.
 */
public class IntrospectionGuardInstrumentation extends SimplePerformantInstrumentation {

    public static final String ERROR_CODE = "INTROSPECTION_DISABLED";

    private static final String SCHEMA_FIELD = "__schema";
    private static final String TYPE_FIELD = "__type";

    private final boolean introspectionEnabled;

    public IntrospectionGuardInstrumentation(boolean introspectionEnabled) {
        this.introspectionEnabled = introspectionEnabled;
    }

    @Override
    public InstrumentationContext<ExecutionResult> beginExecuteOperation(
            InstrumentationExecuteOperationParameters parameters,
            InstrumentationState state) {
        if (!introspectionEnabled && containsIntrospection(parameters.getExecutionContext().getDocument())) {
            GraphQLError error = GraphqlErrorBuilder.newError()
                    .message("GraphQL introspection is disabled")
                    .errorType(ErrorType.ExecutionAborted)
                    .extensions(Map.of("code", ERROR_CODE))
                    .build();
            throw new AbortExecutionException(List.of(error));
        }
        return SimpleInstrumentationContext.noOp();
    }

    static boolean containsIntrospection(Document document) {
        if (document == null) {
            return false;
        }
        for (Definition<?> definition : document.getDefinitions()) {
            SelectionSet selectionSet = null;
            if (definition instanceof OperationDefinition operation) {
                selectionSet = operation.getSelectionSet();
            } else if (definition instanceof FragmentDefinition fragment) {
                selectionSet = fragment.getSelectionSet();
            }
            if (containsIntrospection(selectionSet)) {
                return true;
            }
        }
        return false;
    }

    private static boolean containsIntrospection(SelectionSet selectionSet) {
        if (selectionSet == null) {
            return false;
        }
        for (Selection<?> selection : selectionSet.getSelections()) {
            if (selection instanceof Field field) {
                String name = field.getName();
                if (SCHEMA_FIELD.equals(name) || TYPE_FIELD.equals(name)) {
                    return true;
                }
                if (containsIntrospection(field.getSelectionSet())) {
                    return true;
                }
            } else if (selection instanceof InlineFragment inlineFragment) {
                if (containsIntrospection(inlineFragment.getSelectionSet())) {
                    return true;
                }
            }
            // Les FragmentSpread sont couverts par l'analyse de tous les FragmentDefinition du document.
        }
        return false;
    }
}
