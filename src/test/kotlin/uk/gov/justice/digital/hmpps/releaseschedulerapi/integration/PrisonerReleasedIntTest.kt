package uk.gov.justice.digital.hmpps.releaseschedulerapi.integration

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import uk.gov.justice.digital.hmpps.releaseschedulerapi.domain.referencedata.ReleaseStatus
import uk.gov.justice.digital.hmpps.releaseschedulerapi.event.PersonReference
import uk.gov.justice.digital.hmpps.releaseschedulerapi.event.PrisonerMovementInformation
import uk.gov.justice.digital.hmpps.releaseschedulerapi.event.PrisonerReleased
import uk.gov.justice.digital.hmpps.releaseschedulerapi.integration.config.PersonSummaryOperations
import uk.gov.justice.digital.hmpps.releaseschedulerapi.integration.config.ReleaseOperations
import uk.gov.justice.digital.hmpps.releaseschedulerapi.integration.config.ReleaseOperationsImpl.Companion.release
import uk.gov.justice.digital.hmpps.releaseschedulerapi.service.PrisonerReleasedHandler
import java.time.LocalDate

class PrisonerReleasedIntTest(
  @Autowired ps: PersonSummaryOperations,
  @Autowired ro: ReleaseOperations,
  @Autowired private val personReleasedHandler: PrisonerReleasedHandler,
) : IntegrationTestBase(),
  PersonSummaryOperations by ps,
  ReleaseOperations by ro {

  @Test
  fun `temporary release reason does not complete scheduled release`() {
    val release = givenRelease(release(confirmedReleaseDate = LocalDate.now(), reasonCode = "CR", statusCode = ReleaseStatus.Code.VERIFIED))
    assertThat(release.status.code).isEqualTo(ReleaseStatus.Code.VERIFIED.name)
    personReleasedHandler.handle(prisonerReleasedEvent(release.person.identifier, release.person.prisonCode, "SENT_TO_COURT"))
    val updated = requireNotNull(findRelease(release.id))
    assertThat(updated.status.code).isEqualTo(ReleaseStatus.Code.VERIFIED.name)
  }

  @Test
  fun `pending release completed when person released`() {
    val release = givenRelease(release())
    assertThat(release.status.code).isEqualTo(ReleaseStatus.Code.PENDING.name)
    personReleasedHandler.handle(prisonerReleasedEvent(release.person.identifier, release.person.prisonCode))
    val updated = requireNotNull(findRelease(release.id))
    assertThat(updated.status.code).isEqualTo(ReleaseStatus.Code.COMPLETED.name)
  }

  @Test
  fun `unverified release completed when person released`() {
    val release = givenRelease(release(confirmedReleaseDate = LocalDate.now(), reasonCode = "CR", statusCode = ReleaseStatus.Code.UNVERIFIED))
    assertThat(release.status.code).isEqualTo(ReleaseStatus.Code.UNVERIFIED.name)
    personReleasedHandler.handle(prisonerReleasedEvent(release.person.identifier, release.person.prisonCode))
    val updated = requireNotNull(findRelease(release.id))
    assertThat(updated.status.code).isEqualTo(ReleaseStatus.Code.COMPLETED.name)
  }

  @Test
  fun `verified release completed when person released`() {
    val release = givenRelease(release(confirmedReleaseDate = LocalDate.now(), reasonCode = "CR", statusCode = ReleaseStatus.Code.VERIFIED))
    assertThat(release.status.code).isEqualTo(ReleaseStatus.Code.VERIFIED.name)
    personReleasedHandler.handle(prisonerReleasedEvent(release.person.identifier, release.person.prisonCode))
    val updated = requireNotNull(findRelease(release.id))
    assertThat(updated.status.code).isEqualTo(ReleaseStatus.Code.COMPLETED.name)
  }

  private fun prisonerReleasedEvent(personIdentifier: String, prisonCode: String, reason: String = "RELEASED"): PrisonerReleased = PrisonerReleased(
    PrisonerMovementInformation(personIdentifier, prisonCode, reason),
    PersonReference.withIdentifier(personIdentifier),
  )
}
