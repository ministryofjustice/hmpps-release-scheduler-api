package uk.gov.justice.digital.hmpps.releaseschedulerapi.domain

import jakarta.persistence.criteria.JoinType
import org.springframework.data.jpa.domain.Specification
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.JpaSpecificationExecutor
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.findByIdOrNull
import uk.gov.justice.digital.hmpps.releaseschedulerapi.domain.referencedata.ReleaseStatus
import uk.gov.justice.digital.hmpps.releaseschedulerapi.exception.NotFoundException
import java.time.LocalDate
import java.time.LocalDateTime
import java.util.UUID

interface ReleaseRepository :
  JpaRepository<Release, UUID>,
  JpaSpecificationExecutor<Release> {
  fun findByPersonIdentifierAndStatusCodeIn(
    personIdentifier: String,
    statusCode: List<String> = ReleaseStatus.Code.entries.filter { it != ReleaseStatus.Code.COMPLETED }.map { it.name },
  ): Release?

  fun findAllByPersonIdentifier(personIdentifier: String): List<Release>

  fun findByLegacyBookingIdAndLegacySequenceNumber(legacyBookingId: Long, legacySequenceNumber: Int?): Release?

  @Query(
    """
    select r.id from Release r
    where r.person.identifier = :personIdentifier
    union
    select r.id from Release r
    where r.legacyBookingId in :legacyIds
  """,
  )
  fun findReleaseIds(
    personIdentifier: String,
    legacyIds: Set<Long>,
  ): Set<UUID>

  @Query(
    """
      select ar.username as "username", ar.timestamp as "occurredAt"
      from release_audit ra
      join audit_revision ar on ra.rev_id = ar.id
      where ra.id = :id
      order by rev_id desc limit 1
    """,
    nativeQuery = true,
  )
  fun latestAuditInfo(id: UUID): AuditInfo?
}

data class AuditInfo(val username: String, val occurredAt: LocalDateTime)

fun ReleaseRepository.getRelease(id: UUID) = findByIdOrNull(id) ?: throw NotFoundException("Release not found")

fun statusCodeIn(codes: Set<ReleaseStatus.Code>) = Specification<Release> { rel, _, _ ->
  rel.get<Any>(Release::status.name).get<String>(ReleaseStatus::code.name).`in`(codes.map { it.name })
}

fun matchesPersonIdentifier(personIdentifier: String, prisonCode: String?) = Specification<Release> { rel, _, cb ->
  val person = rel.join<Release, PersonSummary>(Release::person.name, JoinType.INNER)
  cb.and(
    person.matchesIdentifier(cb, personIdentifier),
    prisonCode?.let { person.matchesPrisonCode(cb, it) } ?: cb.conjunction(),
  )
}

fun matchesPersonName(name: String, prisonCode: String) = Specification<Release> { rel, _, cb ->
  val person = rel.join<Release, PersonSummary>(Release::person.name, JoinType.INNER)
  cb.and(
    person.matchesName(cb, name),
    person.matchesPrisonCode(cb, prisonCode),
  )
}

fun matchesPersonPrisonCode(prisonCode: String) = Specification<Release> { rel, _, cb ->
  rel.join<Release, PersonSummary>(Release::person.name, JoinType.INNER).matchesPrisonCode(cb, prisonCode)
}

fun releaseDateBetween(from: LocalDate, to: LocalDate) = Specification<Release> { rel, _, cb ->
  cb.or(
    cb.between(rel.get(Release::confirmedReleaseDate.name), from, to),
    cb.between(rel.get(Release::approvedReleaseDate.name), from, to),
    cb.between(rel.get(Release::autoReleaseDate.name), from, to),
  )
}
