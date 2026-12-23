package uk.gov.justice.digital.hmpps.releaseschedulerapi.sync.internal

import org.springframework.stereotype.Service
import org.springframework.transaction.support.TransactionTemplate
import uk.gov.justice.digital.hmpps.releaseschedulerapi.context.SchedulerContext
import uk.gov.justice.digital.hmpps.releaseschedulerapi.context.SchedulerContext.Companion.SYSTEM_USERNAME
import uk.gov.justice.digital.hmpps.releaseschedulerapi.context.set
import uk.gov.justice.digital.hmpps.releaseschedulerapi.domain.DataSource
import uk.gov.justice.digital.hmpps.releaseschedulerapi.domain.PersonSummary
import uk.gov.justice.digital.hmpps.releaseschedulerapi.domain.Release
import uk.gov.justice.digital.hmpps.releaseschedulerapi.domain.ReleaseRepository
import uk.gov.justice.digital.hmpps.releaseschedulerapi.domain.referencedata.RdProvider
import uk.gov.justice.digital.hmpps.releaseschedulerapi.domain.referencedata.ReferenceDataRepository
import uk.gov.justice.digital.hmpps.releaseschedulerapi.domain.referencedata.ReleaseStatus
import uk.gov.justice.digital.hmpps.releaseschedulerapi.service.PersonSummaryService
import uk.gov.justice.digital.hmpps.releaseschedulerapi.sync.AtAndBy
import uk.gov.justice.digital.hmpps.releaseschedulerapi.sync.ReleaseMapping
import uk.gov.justice.digital.hmpps.releaseschedulerapi.sync.ResyncRelease
import uk.gov.justice.digital.hmpps.releaseschedulerapi.sync.ResyncReleasesRequest
import uk.gov.justice.digital.hmpps.releaseschedulerapi.sync.ResyncResponse
import uk.gov.justice.digital.hmpps.releaseschedulerapi.sync.asEntity
import uk.gov.justice.digital.hmpps.releaseschedulerapi.sync.updateFrom
import java.util.UUID

@Service
class ReleasesResync(
  private val transaction: TransactionTemplate,
  private val rdRepository: ReferenceDataRepository,
  private val releaseRepository: ReleaseRepository,
  private val msa: MigrationSystemAuditRepository,
  private val personSummaryService: PersonSummaryService,
) {
  fun all(personIdentifier: String, request: ResyncReleasesRequest): ResyncResponse {
    SchedulerContext.get().copy(username = SYSTEM_USERNAME, source = DataSource.NOMIS, migratingData = true).set()
    val person = personSummaryService.getWithSave(personIdentifier)
    val mappings = transaction.execute {
      val rdProvider = rdRepository.rdProvider()
      val (releaseLegacyIds, releaseIds) = request.releaseIds()
      val existing = findAllReleases(personIdentifier, releaseIds, releaseLegacyIds)
      val migrationAudits = msa.findAllById(existing.map { it.id })
      val migrationAuditProvider = MigrationAuditProvider(migrationAudits)

      val releaseProvider = { id: UUID?, legacyId: Long, legacySequenceNumber: Int? ->
        existing.firstOrNull { (it.legacyBookingId == legacyId && it.legacySequenceNumber == legacySequenceNumber) || it.id == id }
      }

      val activeDpsSchedule = {
        existing.firstOrNull {
          it.legacySequenceNumber == null && it.legacyBookingId == null && it.status.code != ReleaseStatus.Code.COMPLETED.name
        }
      }

      val mappings: List<ReleaseMapping> = request.releases
        .sortedByDescending { it.created.at }
        .mapIndexed { index, release -> release.resync(person, releaseProvider, activeDpsSchedule, rdProvider, migrationAuditProvider, index == 0) }

      val toKeep = if (existing.isEmpty()) emptyList() else removeNotInResync(mappings, existing)
      if (request.releases.isEmpty() && toKeep.isEmpty()) {
        personSummaryService.remove(person)
      }
      mappings
    }
    return ResyncResponse(mappings)
  }

  private fun findAllReleases(personIdentifier: String, releaseIds: Set<UUID>, legacyIds: Set<Long>): List<Release> {
    val mapped = releaseRepository.findReleaseIds(personIdentifier, legacyIds)
    return releaseRepository.findAllById((releaseIds + mapped).toSet())
  }

  private fun ResyncRelease.resync(
    person: PersonSummary,
    releaseProvider: (UUID?, Long, Int?) -> Release?,
    activeDpsSchedule: () -> Release?,
    rdProvider: RdProvider,
    maProvider: MigrationAuditProvider,
    mostRecentRelease: Boolean,
  ): ReleaseMapping {
    val foundById = releaseProvider(release.dpsId, requireNotNull(release.legacyBookingId), release.legacySequenceNumber)
    val release = (foundById ?: if (mostRecentRelease && release.legacySequenceNumber == null) activeDpsSchedule() else null)
      ?.updateFrom(release, person, rdProvider, mostRecentRelease)
      ?: releaseRepository.save(release.asEntity(person, created.at, rdProvider, mostRecentRelease))
    mergeMigrationAudit(release.id, created, modified, maProvider)
    return ReleaseMapping(release.id, requireNotNull(release.legacyBookingId), release.legacySequenceNumber)
  }

  private fun removeNotInResync(
    mappings: List<ReleaseMapping>,
    existing: List<Release>,
  ): List<Release> {
    val releaseIds = mappings.map { it.dpsId }.toSet()
    val (toKeep, toDelete) = existing.partition { it.id in releaseIds }
    releaseRepository.deleteAll(toDelete)
    return toKeep
  }

  private fun mergeMigrationAudit(
    id: UUID,
    created: AtAndBy,
    modified: AtAndBy?,
    maProvider: MigrationAuditProvider,
  ) {
    maProvider[id]?.also {
      it.createdBy = created.by
      it.createdAt = created.at
      it.modifiedBy = modified?.by
      it.modifiedAt = modified?.at
    } ?: run {
      maProvider.put(
        msa.save(
          MigrationSystemAudit(id, created.at, created.by, modified?.at, modified?.by),
        ),
      )
    }
  }

  private class MigrationAuditProvider(audits: Iterable<MigrationSystemAudit>) {
    private val audits = audits.associateBy { it.id }.toMutableMap()

    operator fun get(id: UUID): MigrationSystemAudit? = audits[id]

    fun put(msa: MigrationSystemAudit) {
      audits[msa.id] = msa
    }
  }
}
