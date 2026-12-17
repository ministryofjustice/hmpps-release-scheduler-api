package uk.gov.justice.digital.hmpps.releaseschedulerapi.service

import org.springframework.data.repository.findByIdOrNull
import org.springframework.stereotype.Service
import org.springframework.transaction.support.TransactionTemplate
import uk.gov.justice.digital.hmpps.releaseschedulerapi.domain.PersonSummary
import uk.gov.justice.digital.hmpps.releaseschedulerapi.domain.PersonSummaryRepository
import uk.gov.justice.digital.hmpps.releaseschedulerapi.exception.NotFoundException
import uk.gov.justice.digital.hmpps.releaseschedulerapi.integration.prisonersearch.Prisoner
import uk.gov.justice.digital.hmpps.releaseschedulerapi.integration.prisonersearch.PrisonerSearchClient

@Service
class PersonSummaryService(
  private val transactionTemplate: TransactionTemplate,
  private val prisonerSearch: PrisonerSearchClient,
  private val personSummaryRepository: PersonSummaryRepository,
) {
  fun findPersonSummary(personIdentifier: String): PersonSummary? = personSummaryRepository.findByIdOrNull(personIdentifier)

  fun getWithSave(personIdentifier: String): PersonSummary = findPersonSummary(personIdentifier)
    ?: prisonerSearch.getPrisoner(personIdentifier)?.let { prisoner -> personSummaryRepository.save(prisoner.summary()) }
    ?: throw NotFoundException("Prisoner not found")

  fun updateExistingDetails(prisonNumber: String): PersonSummary? {
    val prisoner = requireNotNull(prisonerSearch.getPrisoner(prisonNumber)) { "Prisoner number invalid" }
    return transactionTemplate.execute {
      personSummaryRepository.findByIdOrNull(prisonNumber)
        ?.update(prisoner.firstName, prisoner.lastName, prisoner.responsiblePrison())
    }
  }

  fun remove(personSummary: PersonSummary) = personSummaryRepository.delete(personSummary)

  private fun Prisoner.summary() = PersonSummary(firstName, lastName, responsiblePrison(), prisonerNumber)
}
