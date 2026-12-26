package io.arkitik.travako.liquibase

/** Every contract group on every database; H2 needs no container, the others need Docker. */
internal class H2InstallTest : InstallContract(H2Target)
internal class PostgresInstallTest : InstallContract(POSTGRES)
internal class MysqlInstallTest : InstallContract(MYSQL)
internal class OracleInstallTest : InstallContract(ORACLE)

internal class H2RepresentativeTest : RepresentativeContract(H2Target)
internal class PostgresRepresentativeTest : RepresentativeContract(POSTGRES)
internal class MysqlRepresentativeTest : RepresentativeContract(MYSQL)
internal class OracleRepresentativeTest : RepresentativeContract(ORACLE)

internal class H2RefusalTest : RefusalContract(H2Target)
internal class PostgresRefusalTest : RefusalContract(POSTGRES)
internal class MysqlRefusalTest : RefusalContract(MYSQL)
internal class OracleRefusalTest : RefusalContract(ORACLE)

internal class H2RerunTest : RerunContract(H2Target)
internal class PostgresRerunTest : RerunContract(POSTGRES)
internal class MysqlRerunTest : RerunContract(MYSQL)
internal class OracleRerunTest : RerunContract(ORACLE)

internal class H2ScaleTest : ScaleContract(H2Target)
internal class PostgresScaleTest : ScaleContract(POSTGRES)
internal class MysqlScaleTest : ScaleContract(MYSQL)
internal class OracleScaleTest : ScaleContract(ORACLE)

internal class H2LaterRunsTest : LaterRunsContract(H2Target)
internal class PostgresLaterRunsTest : LaterRunsContract(POSTGRES)
internal class MysqlLaterRunsTest : LaterRunsContract(MYSQL)
internal class OracleLaterRunsTest : LaterRunsContract(ORACLE)
