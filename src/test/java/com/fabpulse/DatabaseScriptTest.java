package com.fabpulse;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import com.fabpulse.support.IntegrationTest;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.Container.ExecResult;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.MountableFile;

/** 手動執行 fabpulse.sql，要和 Flyway 自動建立的資料庫一樣，而且後端能接著使用。 */
@IntegrationTest
class DatabaseScriptTest {

	private static final List<String> STRUCTURE = List.of("""
			SELECT table_name || '.' || column_name || ' ' || data_type || ' ' || is_nullable || ' '
			       || coalesce(character_maximum_length::text, '') || ' ' || coalesce(column_default, '') || ' '
			       || coalesce(col_description((table_schema || '.' || table_name)::regclass, ordinal_position), '')
			FROM information_schema.columns
			WHERE table_schema = 'public' AND table_name <> 'flyway_schema_history' ORDER BY 1
			""", """
			SELECT indexdef FROM pg_indexes
			WHERE schemaname = 'public' AND tablename <> 'flyway_schema_history' ORDER BY 1
			""", """
			SELECT conrelid::regclass || ' ' || conname || ' ' || pg_get_constraintdef(oid) FROM pg_constraint
			WHERE connamespace = 'public'::regnamespace AND conrelid <> 'flyway_schema_history'::regclass ORDER BY 1
			""", "SELECT equipment_code || ' ' || name || ' ' || line_id || ' ' || location FROM equipment ORDER BY 1");

	@Autowired
	private PostgreSQLContainer postgres;

	@Autowired
	private JdbcClient migrated;

	@Value("${spring.flyway.baseline-version}")
	private String baselineVersion;

	@Test
	void scriptBuildsTheSameDatabaseAndBackendCanUseIt() throws Exception {
		postgres.copyFileToContainer(MountableFile.forHostPath("fabpulse.sql"), "/tmp/fabpulse.sql");
		assertThat(runScript().getExitCode()).isZero();

		var dataSource = new DriverManagerDataSource(
				postgres.getJdbcUrl().replace("/" + postgres.getDatabaseName(), "/fabpulse"), postgres.getUsername(),
				postgres.getPassword());
		JdbcClient scripted = JdbcClient.create(dataSource);
		long events = count(scripted);
		assertThat(events).isGreaterThan(800);

		Flyway.configure()
			.dataSource(dataSource)
			.locations("classpath:db/migration", "classpath:db/demo")
			.baselineOnMigrate(true)
			.baselineVersion(baselineVersion)
			.load()
			.migrate();

		for (String sql : STRUCTURE) {
			assertThat(rows(scripted, sql)).isNotEmpty().isEqualTo(rows(migrated, sql));
		}
		assertThat(count(scripted)).isEqualTo(events);

		// 不小心再執行一次時要停止，不能改到資料
		assertThat(runScript().getExitCode()).isNotZero();
		assertThat(count(scripted)).isEqualTo(events);
	}

	private ExecResult runScript() throws Exception {
		return postgres.execInContainer("psql", "-U", postgres.getUsername(), "-d", postgres.getDatabaseName(), "-f",
				"/tmp/fabpulse.sql");
	}

	private static long count(JdbcClient jdbc) {
		return jdbc.sql("SELECT count(*) FROM equipment_event").query(Long.class).single();
	}

	private static List<String> rows(JdbcClient jdbc, String sql) {
		return jdbc.sql(sql).query(String.class).list();
	}

}
