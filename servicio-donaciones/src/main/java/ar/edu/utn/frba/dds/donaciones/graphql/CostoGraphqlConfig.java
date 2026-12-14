package ar.edu.utn.frba.dds.donaciones.graphql;

import graphql.ExecutionResult;
import graphql.GraphqlErrorBuilder;
import graphql.execution.AbortExecutionException;
import graphql.execution.instrumentation.Instrumentation;
import graphql.execution.instrumentation.InstrumentationContext;
import graphql.execution.instrumentation.InstrumentationState;
import graphql.execution.instrumentation.SimpleInstrumentationContext;
import graphql.execution.instrumentation.SimplePerformantInstrumentation;
import graphql.execution.instrumentation.parameters.InstrumentationExecuteOperationParameters;
import graphql.normalized.ExecutableNormalizedField;
import graphql.normalized.ExecutableNormalizedOperationFactory;
import java.util.ArrayDeque;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.util.Assert;

/** Presupuesto por operación, adicional al límite de peticiones HTTP. No cambia el dominio. */
@Configuration(proxyBeanMethods = false)
public class CostoGraphqlConfig {
    private static final Set<String> PAGINADAS = Set.of("donaciones", "misDonaciones", "entidadesBeneficiarias");

    @Bean
    Instrumentation limiteCostoGraphql(@Value("${donatrack.graphql.max-query-cost:3000}") int maximo) {
        Assert.isTrue(maximo > 0, "El costo máximo de GraphQL debe ser positivo");
        return new SimplePerformantInstrumentation() {
            @Override
            public InstrumentationContext<ExecutionResult> beginExecuteOperation(
                    InstrumentationExecuteOperationParameters parametros, InstrumentationState estado) {
                var contexto = parametros.getExecutionContext();
                try {
                    // El motor expande fragmentos por alias y resuelve variables, defaults y directivas.
                    // Acotar también la normalización evita expandir fragmentos sin límite antes de medir.
                    var operacion = ExecutableNormalizedOperationFactory.createExecutableNormalizedOperation(
                            contexto.getGraphQLSchema(), contexto.getDocument(),
                            contexto.getExecutionInput().getOperationName(), contexto.getCoercedVariables(),
                            ExecutableNormalizedOperationFactory.Options.defaultOptions()
                                    .graphQLContext(contexto.getGraphQLContext()).locale(contexto.getLocale())
                                    .maxFieldsCount(maximo));
                    long costo = 0; // Local a esta operación, nunca compartido entre peticiones.
                    for (var raiz : operacion.getTopLevelFields()) {
                        boolean paginada = PAGINADAS.contains(raiz.getFieldName());
                        int size = paginada
                                ? ((Number) raiz.getResolvedArguments().getOrDefault("size", 20)).intValue() : 1;
                        // Los valores inválidos conservan la validación de paginación existente.
                        int multiplicador = Math.max(1, Math.min(size, 100));
                        costo += paginada ? 100 : 1;
                        if (costo > maximo) throw presupuestoExcedido(maximo);
                        var pendientes = new ArrayDeque<ExecutableNormalizedField>(raiz.getChildren());
                        while (!pendientes.isEmpty()) {
                            var campo = pendientes.removeFirst();
                            costo += multiplicador;
                            if (costo > maximo) throw presupuestoExcedido(maximo);
                            pendientes.addAll(campo.getChildren());
                        }
                    }
                } catch (AbortExecutionException excedido) {
                    throw presupuestoExcedido(maximo);
                }
                return SimpleInstrumentationContext.noOp();
            }
        };
    }

    private static AbortExecutionException presupuestoExcedido(int maximo) {
        return new AbortExecutionException(List.of(GraphqlErrorBuilder.newError()
                .message("La consulta supera el costo máximo permitido (%d)", maximo)
                .errorType(graphql.ErrorType.ValidationError)
                .extensions(Map.of("code", "QUERY_COST_LIMIT_EXCEEDED", "maxCost", maximo))
                .build()));
    }
}
