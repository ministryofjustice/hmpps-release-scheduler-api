package uk.gov.justice.digital.hmpps.releaseschedulerapi.integration.sync

import org.assertj.core.api.Assertions.assertThat
import org.hibernate.envers.RevisionType
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.data.repository.findByIdOrNull
import uk.gov.justice.digital.hmpps.releaseschedulerapi.access.Roles
import uk.gov.justice.digital.hmpps.releaseschedulerapi.context.SchedulerContext
import uk.gov.justice.digital.hmpps.releaseschedulerapi.context.SchedulerContext.Companion.SYSTEM_USERNAME
import uk.gov.justice.digital.hmpps.releaseschedulerapi.domain.DataSource
import uk.gov.justice.digital.hmpps.releaseschedulerapi.domain.HmppsDomainEvent
import uk.gov.justice.digital.hmpps.releaseschedulerapi.domain.Release
import uk.gov.justice.digital.hmpps.releaseschedulerapi.domain.publication
import uk.gov.justice.digital.hmpps.releaseschedulerapi.domain.referencedata.ReleaseStatus
import uk.gov.justice.digital.hmpps.releaseschedulerapi.domain.releasedate.AutoReleaseDate
import uk.gov.justice.digital.hmpps.releaseschedulerapi.domain.releasedate.AutoReleaseType
import uk.gov.justice.digital.hmpps.releaseschedulerapi.domain.releasedate.GroupedReleaseDates
import uk.gov.justice.digital.hmpps.releaseschedulerapi.event.ReleaseMigrated
import uk.gov.justice.digital.hmpps.releaseschedulerapi.integration.DataGenerator.newId
import uk.gov.justice.digital.hmpps.releaseschedulerapi.integration.DataGenerator.personIdentifier
import uk.gov.justice.digital.hmpps.releaseschedulerapi.integration.DataGenerator.prisonCode
import uk.gov.justice.digital.hmpps.releaseschedulerapi.integration.DataGenerator.username
import uk.gov.justice.digital.hmpps.releaseschedulerapi.integration.IntegrationTestBase
import uk.gov.justice.digital.hmpps.releaseschedulerapi.integration.config.PersonSummaryOperations
import uk.gov.justice.digital.hmpps.releaseschedulerapi.integration.config.PersonSummaryOperations.Companion.personSummary
import uk.gov.justice.digital.hmpps.releaseschedulerapi.integration.config.ReleaseOperations
import uk.gov.justice.digital.hmpps.releaseschedulerapi.integration.config.ReleaseOperationsImpl.Companion.release
import uk.gov.justice.digital.hmpps.releaseschedulerapi.integration.wiremock.PrisonerSearchExtension.Companion.prisonerSearch
import uk.gov.justice.digital.hmpps.releaseschedulerapi.integration.wiremock.PrisonerSearchServer.Companion.prisoner
import uk.gov.justice.digital.hmpps.releaseschedulerapi.sync.AtAndBy
import uk.gov.justice.digital.hmpps.releaseschedulerapi.sync.ResyncRelease
import uk.gov.justice.digital.hmpps.releaseschedulerapi.sync.ResyncReleasesRequest
import uk.gov.justice.digital.hmpps.releaseschedulerapi.sync.ResyncResponse
import uk.gov.justice.digital.hmpps.releaseschedulerapi.sync.SyncRelease
import uk.gov.justice.digital.hmpps.releaseschedulerapi.sync.internal.MigrationSystemAuditRepository
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.temporal.ChronoUnit

class ResyncReleasesIntTest(
  @Autowired personOps: PersonSummaryOperations,
  @Autowired releaseOps: ReleaseOperations,
  @Autowired private val msaRepository: MigrationSystemAuditRepository,
) : IntegrationTestBase(),
  PersonSummaryOperations by personOps,
  ReleaseOperations by releaseOps {

  @Test
  fun `401 unauthorised without a valid token`() {
    webTestClient
      .put()
      .uri(RESYNC, personIdentifier())
      .bodyValue(resyncRequest())
      .exchange()
      .expectStatus()
      .isUnauthorized
  }

  @Test
  fun `403 forbidden without correct role`() {
    sendReleases(personIdentifier(), resyncRequest(), Roles.RELEASE_SCHEDULER_UI).expectStatus().isForbidden
  }

  @Test
  fun `200 ok can migrate data`() {
    val prisonCode = prisonCode()
    val prisoner = prisonerSearch.givenPrisoner(prisoner(prisonCode))
    val request = resyncRequest(
      listOf(
        resyncRelease(
          release = syncRelease(
            statusCode = SyncRelease.EXPIRED,
            verified = true,
            releaseDate = LocalDate.now().minusDays(3),
          ),
          modified = AtAndBy(LocalDateTime.now(), username()),
        ),
        resyncRelease(
          release = syncRelease(
            releaseDate = LocalDate.now().plusDays(3),
            statusCode = SyncRelease.SCHEDULED,
          ),
        ),
      ),
    )

    val res = sendReleases(prisoner.prisonerNumber, request).successResponse<ResyncResponse>()
    assertThat(res.releases).hasSize(2)

    res.releases.forEach { r ->
      val saved = requireNotNull(findRelease(r.dpsId))
      val detail = request.releases.first { it.release.legacyBookingId == r.legacyBookingId }
      saved verifyAgainst detail.release
      assertThat(saved.autoReleaseDate).isEqualTo(detail.release.autoReleaseDate)
      assertThat(saved.approvedReleaseDate).isEqualTo(detail.release.approvedReleaseDate)
      val msa = requireNotNull(msaRepository.findByIdOrNull(saved.id))
      assertThat(msa.createdBy).isEqualTo(detail.created.by)
      detail.modified?.also { assertThat(msa.modifiedBy).isEqualTo(it.by) }

      verifyAudit(
        saved,
        RevisionType.ADD,
        setOf(HmppsDomainEvent::class.simpleName!!, Release::class.simpleName!!),
        SchedulerContext.get().copy(username = SYSTEM_USERNAME, source = DataSource.NOMIS),
      )
    }

    val rls = res.releases.mapNotNull { findRelease(it.dpsId) }
    assertThat(rls).hasSize(2)
    verifyEventPublications(
      rls.first(),
      rls.flatMap { rl ->
        setOfNotNull(
          ReleaseMigrated(rl.person.identifier, rl.id, DataSource.NOMIS).publication(rl.id) { false },
        )
      }.toSet(),
    )
  }

  @Test
  fun `200 ok can remove data`() {
    val person = givenPersonSummary(personSummary())
    val rel = givenRelease(release(person.identifier))

    val request = resyncRequest(listOf())

    val res = sendReleases(person.identifier, request).successResponse<ResyncResponse>()
    assertThat(res.releases).isEmpty()

    assertThat(findPersonSummary(person.identifier)).isNull()

    verifyAudit(
      rel,
      RevisionType.DEL,
      setOf(Release::class.simpleName!!),
      SchedulerContext.get().copy(username = SYSTEM_USERNAME, source = DataSource.NOMIS),
    )
  }

  @Test
  fun `200 ok can merge data`() {
    val person = givenPersonSummary(personSummary())
    val prev = givenRelease(
      release(
        person.identifier,
        statusCode = ReleaseStatus.Code.COMPLETED,
        confirmedReleaseDate = LocalDate.now().minusDays(3),
        reasonCode = "CR",
        legacyBookingId = newId(),
      ),
    )
    val rel = givenRelease(release(person.identifier, legacyBookingId = newId()))

    val request = resyncRequest(
      listOf(
        resyncRelease(
          release = prev.syncRelease().copy(
            dpsId = null,
            legacyBookingId = newId(),
            statusCode = SyncRelease.EXPIRED,
            reasonCode = "DA",
            releaseDate = LocalDate.now().minusDays(15),
          ),
        ),
        resyncRelease(
          release = rel.syncRelease()
            .copy(releaseDate = LocalDate.now().plusDays(5), reasonCode = "DS", statusCode = SyncRelease.SCHEDULED),
        ),
      ),
    )

    val newRelease = request.releases.first()

    val res = sendReleases(person.identifier, request).successResponse<ResyncResponse>()
    assertThat(res.releases).hasSize(2)

    res.releases.forEach { rl ->
      val saved = requireNotNull(findRelease(rl.dpsId))
      val detail = request.releases.first { it.release.legacyBookingId == rl.legacyBookingId }
      saved verifyAgainst detail.release
      assertThat(saved.autoReleaseDate).isEqualTo(detail.release.autoReleaseDate)
      assertThat(saved.approvedReleaseDate).isEqualTo(detail.release.approvedReleaseDate)
      val msa = requireNotNull(msaRepository.findByIdOrNull(saved.id))
      assertThat(msa.createdBy).isEqualTo(detail.created.by)
      detail.modified?.also { assertThat(msa.modifiedBy).isEqualTo(it.by) }

      verifyAudit(
        saved,
        if (saved.legacyBookingId == newRelease.release.legacyBookingId) RevisionType.ADD else RevisionType.MOD,
        setOf(HmppsDomainEvent::class.simpleName!!, Release::class.simpleName!!),
        SchedulerContext.get().copy(username = SYSTEM_USERNAME, source = DataSource.NOMIS),
      )
    }

    verifyAudit(
      prev,
      RevisionType.DEL,
      setOf(HmppsDomainEvent::class.simpleName!!, Release::class.simpleName!!),
      SchedulerContext.get().copy(username = SYSTEM_USERNAME, source = DataSource.NOMIS),
    )
  }

  @Test
  fun `200 ok can re-migrate data without dps ids`() {
    val person = givenPersonSummary(personSummary())
    val rel = givenRelease(release(person.identifier, legacyBookingId = newId()))

    val request = resyncRequest(
      listOf(
        resyncRelease(
          release = syncRelease(
            releaseDate = LocalDate.now().plusDays(7),
            reasonCode = "DS",
            legacyBookingId = requireNotNull(rel.legacyBookingId),
            legacySequenceNumber = rel.legacySequenceNumber,
          ),
        ),
      ),
    )

    val res = sendReleases(person.identifier, request).successResponse<ResyncResponse>()
    assertThat(res.releases).hasSize(1)

    val saved = requireNotNull(findRelease(res.releases.single().dpsId))
    val detail = request.releases.single()
    saved verifyAgainst detail.release
    assertThat(saved.autoReleaseDate).isEqualTo(detail.release.autoReleaseDate)
    assertThat(saved.approvedReleaseDate).isEqualTo(detail.release.approvedReleaseDate)
    val msa = requireNotNull(msaRepository.findByIdOrNull(saved.id))
    assertThat(msa.createdBy).isEqualTo(detail.created.by)
    detail.modified?.also { assertThat(msa.modifiedBy).isEqualTo(it.by) }

    verifyAudit(
      saved,
      RevisionType.MOD,
      setOf(
        HmppsDomainEvent::class.simpleName!!,
        Release::class.simpleName!!,
      ),
      SchedulerContext.get().copy(username = SYSTEM_USERNAME, source = DataSource.NOMIS),
    )
  }

  @Test
  fun `200 ok can match active dps only release schedule with resync`() {
    val release = givenRelease(
      release(
        groupedDates = GroupedReleaseDates(
          autoDates = listOf(
            AutoReleaseDate(
              AutoReleaseType.CRD,
              LocalDate.now().plusDays(12),
            ),
          ),
          approvedDates = listOf(),
        ),
      ),
    )

    val request = resyncRequest(
      listOf(
        resyncRelease(
          release = syncRelease(
            verified = true,
            releaseDate = LocalDate.now().minusDays(3),
          ),
          created = AtAndBy(LocalDateTime.now().minusHours(6), username()),
          modified = AtAndBy(LocalDateTime.now().minusHours(1), username()),
        ),
        resyncRelease(
          release = syncRelease(
            releaseDate = LocalDate.now().plusDays(3),
            reasonCode = "CR",
            statusCode = SyncRelease.SCHEDULED,
            legacySequenceNumber = null,
          ),
          created = AtAndBy(LocalDateTime.now(), username()),
        ),
      ),
    )

    val res = sendReleases(release.person.identifier, request).successResponse<ResyncResponse>()
    assertThat(res.releases).hasSize(2)

    val saved = requireNotNull(findRelease(release.id))
    assertThat(saved.groupedDates).isEqualTo(release.groupedDates)
    saved verifyAgainst request.releases.last().release

    val new = requireNotNull(findRelease(res.releases.last().dpsId))
    new verifyAgainst request.releases.first().release
  }

  private fun resyncRequest(releases: List<ResyncRelease> = listOf()) = ResyncReleasesRequest(releases)

  private fun resyncRelease(
    release: SyncRelease = syncRelease(),
    created: AtAndBy = AtAndBy(LocalDateTime.now().minusDays(1).truncatedTo(ChronoUnit.SECONDS), username()),
    modified: AtAndBy? = null,
  ) = ResyncRelease(release, created, modified)

  private fun sendReleases(
    personIdentifier: String,
    request: ResyncReleasesRequest,
    role: String? = Roles.LEGACY_SYNC,
  ) = webTestClient
    .put()
    .uri(RESYNC, personIdentifier)
    .bodyValue(request)
    .headers(setAuthorisation(username = DEFAULT_USERNAME, roles = listOfNotNull(role)))
    .exchange()

  companion object {
    const val RESYNC = "/resync/releases/{personIdentifier}"
  }
}
