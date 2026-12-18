package uk.gov.justice.digital.hmpps.releaseschedulerapi.sync.internal

import com.microsoft.applicationinsights.TelemetryClient
import org.springframework.data.repository.findByIdOrNull
import org.springframework.stereotype.Service
import org.springframework.transaction.support.TransactionTemplate
import uk.gov.justice.digital.hmpps.releaseschedulerapi.context.SchedulerContext
import uk.gov.justice.digital.hmpps.releaseschedulerapi.context.set
import uk.gov.justice.digital.hmpps.releaseschedulerapi.domain.Release
import uk.gov.justice.digital.hmpps.releaseschedulerapi.domain.ReleaseRepository
import uk.gov.justice.digital.hmpps.releaseschedulerapi.domain.referencedata.ReferenceDataRepository
import uk.gov.justice.digital.hmpps.releaseschedulerapi.domain.referencedata.ReleaseStatus
import uk.gov.justice.digital.hmpps.releaseschedulerapi.exception.ConflictException
import uk.gov.justice.digital.hmpps.releaseschedulerapi.service.PersonSummaryService
import uk.gov.justice.digital.hmpps.releaseschedulerapi.sync.ReferenceId
import uk.gov.justice.digital.hmpps.releaseschedulerapi.sync.SyncReleaseRequest
import uk.gov.justice.digital.hmpps.releaseschedulerapi.sync.asEntity
import uk.gov.justice.digital.hmpps.releaseschedulerapi.sync.updateFrom

@Service
class ReleaseSync(
  private val transactionTemplate: TransactionTemplate,
  private val personSummaryService: PersonSummaryService,
  private val rdRepository: ReferenceDataRepository,
  private val releaseRepository: ReleaseRepository,
  private val telemetryClient: TelemetryClient,
) {
  fun release(personIdentifier: String, request: SyncReleaseRequest): ReferenceId = with(request) {
    SchedulerContext.get().copy(
      requestAt = occurredAt,
      username = syncUser.username,
      caseloadId = syncUser.activeCaseloadId,
    ).set()

    val person = personSummaryService.getWithSave(personIdentifier)
    val (saved, canUpdate) = transactionTemplate.execute {
      val rdProvider = rdRepository.rdProvider()
      val existing: Release? = (
        release.dpsId?.let { releaseRepository.findByIdOrNull(it) }
          ?: release.legacyBookingId?.let {
            releaseRepository.findByLegacyBookingIdAndLegacySequenceNumber(it, release.legacySequenceNumber)
          }
        ) ?: releaseRepository.findActiveRelease(personIdentifier)?.takeIf {
        it.legacyBookingId == null && it.legacySequenceNumber == null && release.legacySequenceNumber == null
      }
      val canUpdate = existing?.status?.code != ReleaseStatus.Code.COMPLETED.name
      val saved = if (canUpdate) {
        existing?.updateFrom(release, person, rdProvider, release.legacySequenceNumber == null)
          ?: releaseRepository.save(release.asEntity(person, occurredAt, rdProvider, release.legacySequenceNumber == null))
      } else {
        telemetryClient.trackEvent(
          "UpdateToCompletedRelease",
          mapOf(
            "personIdentifier" to personIdentifier,
            "releaseId" to existing.id.toString(),
            "bookingId" to release.legacyBookingId?.toString(),
            "sequenceNo" to release.legacySequenceNumber?.toString(),
          ),
          mapOf(),
        )
        existing.applyLegacyIds(release.legacyBookingId, release.legacySequenceNumber)
      }
      saved to canUpdate
    }
    if (!canUpdate) {
      throw ConflictException("Unable to edit a completed release.")
    }
    ReferenceId(saved.id)
  }
}
