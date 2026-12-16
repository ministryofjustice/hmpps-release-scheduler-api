package uk.gov.justice.digital.hmpps.releaseschedulerapi.sync.internal

import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import uk.gov.justice.digital.hmpps.releaseschedulerapi.context.SchedulerContext.Companion.SYSTEM_USERNAME
import uk.gov.justice.digital.hmpps.releaseschedulerapi.domain.AuditInfo
import uk.gov.justice.digital.hmpps.releaseschedulerapi.domain.ReleaseRepository
import uk.gov.justice.digital.hmpps.releaseschedulerapi.domain.getRelease
import uk.gov.justice.digital.hmpps.releaseschedulerapi.sync.ReconciliationRelease
import uk.gov.justice.digital.hmpps.releaseschedulerapi.sync.ReconciliationResponse
import uk.gov.justice.digital.hmpps.releaseschedulerapi.sync.SyncRelease
import uk.gov.justice.digital.hmpps.releaseschedulerapi.sync.SyncReleaseResponse
import uk.gov.justice.digital.hmpps.releaseschedulerapi.sync.forSync
import java.time.LocalDateTime
import java.util.UUID

@Transactional(readOnly = true)
@Service
class RetrieveForSync(
  private val releaseRepository: ReleaseRepository,
) {
  fun release(id: UUID): SyncReleaseResponse {
    val release = releaseRepository.getRelease(id).forSync()
    return release.withAuditInfo(releaseRepository.latestAuditInfo(id))
  }

  fun all(personIdentifier: String): ReconciliationResponse = releaseRepository.findAllByPersonIdentifier(personIdentifier)
    .map { ReconciliationRelease(it.forSync(), it.anchorDateTime) }
    .let { ReconciliationResponse(it) }
}

private fun SyncRelease.withAuditInfo(auditInfo: AuditInfo?): SyncReleaseResponse = SyncReleaseResponse(
  occurredAt = auditInfo?.occurredAt ?: LocalDateTime.now(),
  username = auditInfo?.username ?: SYSTEM_USERNAME,
  release = this,
)
