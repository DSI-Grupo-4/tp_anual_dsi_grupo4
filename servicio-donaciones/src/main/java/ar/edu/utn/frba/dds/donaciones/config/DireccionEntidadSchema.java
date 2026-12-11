package ar.edu.utn.frba.dds.donaciones.config;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import javax.sql.DataSource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.config.BeanFactoryPostProcessor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Agrega las columnas de coordenadas de la sede a instalaciones que ya tienen la tabla creada,
 * para que {@code ddl-auto=validate} no rechace el arranque. Es aditiva e idempotente.
 *
 * <p>No corta el arranque si falla: la ampliación es una comodidad para bases preexistentes, no
 * la fuente de verdad del esquema (esa es {@code db/donaciones.sql}). Si el usuario de la base no
 * tiene privilegio {@code ALTER}, o dos instancias arrancan a la vez y una pierde la carrera,
 * queda una advertencia en el log y es la validación de Hibernate la que informa si de verdad
 * falta una columna.
 */
@Configuration
public class DireccionEntidadSchema {

    private static final Logger log = LoggerFactory.getLogger(DireccionEntidadSchema.class);

    private static final String TABLA = "entidad_beneficiaria";
    private static final List<String> COLUMNAS = List.of("dir_latitud", "dir_longitud");

    @Bean
    static BeanFactoryPostProcessor direccionEntidadAntesDeJpa() {
        return factory -> {
            if (factory.containsBeanDefinition("entityManagerFactory")) {
                var bean = factory.getBeanDefinition("entityManagerFactory");
                var dependencias = new ArrayList<>(Arrays.asList(
                        bean.getDependsOn() == null ? new String[0] : bean.getDependsOn()));
                dependencias.add("ampliarDireccionEntidad");
                bean.setDependsOn(dependencias.toArray(String[]::new));
            }
        };
    }

    @Bean
    Boolean ampliarDireccionEntidad(DataSource source) {
        try (var conexion = source.getConnection()) {
            Set<String> columnas = columnasExistentes(conexion);
            // En pruebas con create-drop la tabla todavía no existe: la crea Hibernate.
            if (columnas.isEmpty()) {
                return true;
            }
            for (String columna : COLUMNAS) {
                if (!columnas.contains(columna)) {
                    agregar(conexion, columna);
                }
            }
        } catch (SQLException e) {
            log.warn("No se pudo ampliar {} con las coordenadas de la sede: {}."
                    + " Si las columnas faltan de verdad, lo informa la validación del esquema.",
                    TABLA, e.getMessage());
        }
        return true;
    }

    private static Set<String> columnasExistentes(Connection conexion) throws SQLException {
        Set<String> columnas = new HashSet<>();
        try (var rs = conexion.getMetaData().getColumns(conexion.getCatalog(), null, TABLA, null)) {
            while (rs.next()) {
                columnas.add(rs.getString("COLUMN_NAME").toLowerCase(Locale.ROOT));
            }
        }
        return columnas;
    }

    /** Una columna duplicada no es un error: la agregó otra instancia entre el relevamiento y el ALTER. */
    private static void agregar(Connection conexion, String columna) {
        try (Statement stmt = conexion.createStatement()) {
            stmt.executeUpdate("ALTER TABLE " + TABLA + " ADD COLUMN " + columna + " DOUBLE NULL");
        } catch (SQLException e) {
            log.warn("No se pudo agregar {}.{}: {}", TABLA, columna, e.getMessage());
        }
    }
}
