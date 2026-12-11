package ar.edu.utn.frba.dds.donaciones.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import javax.sql.DataSource;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * La ampliación del esquema es una comodidad para bases preexistentes: si falla, el servicio
 * tiene que arrancar igual. Un ALTER que no se puede ejecutar no es motivo para dejar la
 * aplicación abajo, porque es la validación del esquema la que decide si falta algo de verdad.
 */
class DireccionEntidadSchemaTest {

    private final DireccionEntidadSchema schema = new DireccionEntidadSchema();

    @Test
    @DisplayName("si no se puede abrir la conexión, el arranque sigue")
    void sinConexionElArranqueSigue() throws SQLException {
        DataSource source = mock(DataSource.class);
        when(source.getConnection()).thenThrow(new SQLException("sin acceso a la base"));

        assertThatCode(() -> schema.ampliarDireccionEntidad(source)).doesNotThrowAnyException();
        assertThat(schema.ampliarDireccionEntidad(source)).isTrue();
    }

    @Test
    @DisplayName("si el ALTER falla por falta de privilegios, el arranque sigue")
    void sinPrivilegioAlterElArranqueSigue() throws SQLException {
        DataSource source = conSchemaQueFallaEnElAlter(new SQLException("ALTER denegado"));

        assertThatCode(() -> schema.ampliarDireccionEntidad(source)).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("si otra instancia agregó la columna primero, el arranque sigue")
    void columnaDuplicadaElArranqueSigue() throws SQLException {
        DataSource source = conSchemaQueFallaEnElAlter(new SQLException("Duplicate column name 'dir_latitud'"));

        assertThatCode(() -> schema.ampliarDireccionEntidad(source)).doesNotThrowAnyException();
    }

    /** Tabla existente sin las columnas de coordenadas, con un ALTER que revienta. */
    private static DataSource conSchemaQueFallaEnElAlter(SQLException alFallar) throws SQLException {
        ResultSet columnas = mock(ResultSet.class);
        when(columnas.next()).thenReturn(true, false);
        when(columnas.getString("COLUMN_NAME")).thenReturn("id");

        DatabaseMetaData metadatos = mock(DatabaseMetaData.class);
        when(metadatos.getColumns(any(), any(), anyString(), any())).thenReturn(columnas);

        Statement stmt = mock(Statement.class);
        when(stmt.executeUpdate(anyString())).thenThrow(alFallar);

        Connection conexion = mock(Connection.class);
        when(conexion.getMetaData()).thenReturn(metadatos);
        when(conexion.getCatalog()).thenReturn("donaciones");
        when(conexion.createStatement()).thenReturn(stmt);

        DataSource source = mock(DataSource.class);
        when(source.getConnection()).thenReturn(conexion);
        return source;
    }
}
