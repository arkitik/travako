package io.arkitik.travako.liquibase

import kotlin.test.Test
import kotlin.test.assertTrue

/** A database with no v3 job table: new install, a wrong prefix, a forgotten underscore. */
internal class NoV3TablesCheckTest : CheckBase() {
    @Test
    fun `a database without the v3 job table passes when neither a zone nor a prefix is set`() {
        check(null)
        check("")
    }

    @Test
    fun `a zone or a prefix with no matching v3 job table is refused and names the tables looked for`() {
        val withZone = refusal("Asia/Amman")
        assertTrue("travako_job_instance" in withZone && "travako_job_instance_param" in withZone, withZone)
        val withPrefix = refusal(null, "app_")
        assertTrue("app_travako_job_instance" in withPrefix.lowercase(), withPrefix)
    }

    @Test
    fun `a prefix without the underscore that v3 adds is refused with the hint`() {
        V3Schema.create(db.connection(), "h2", "app_")
        val message = refusal(null, "app")
        assertTrue("apptravako_job_instance" in message.lowercase() && "'app_'" in message.lowercase(), message)
    }

    @Test
    fun `travako new-install lets a run with a zone or a prefix proceed when there are no v3 tables`() {
        check("Asia/Amman", newInstall = "true")
        check(null, "app_", "TRUE")
    }

    @Test
    fun `a v3 job table under another prefix stops the run, also for a new install, and names what was found`() {
        V3Schema.create(db.connection(), "h2", "app_")
        val none = refusal(null)
        assertTrue("app_travako_job_instance" in none.lowercase() && "'app_'" in none.lowercase(), none)
        val newInstall = refusal(null, newInstall = "true")
        assertTrue("app_travako_job_instance" in newInstall.lowercase(), newInstall)
        val wrong = refusal("Asia/Amman", "other_", "true")
        val names = wrong.lowercase()
        assertTrue("other_travako_job_instance" in names && "app_travako_job_instance" in names, wrong)
        check(null, "app_")
    }

    @Test
    fun `an unprefixed v3 job table stops a run that gives a prefix, and the right prefix passes`() {
        V3Schema.create(db.connection(), "h2")
        val message = refusal(null, "app_", "true")
        val names = message.lowercase()
        assertTrue("travako_job_instance" in names && "named app_travako_job_instance" in names, message)
        check(null)
    }
}
