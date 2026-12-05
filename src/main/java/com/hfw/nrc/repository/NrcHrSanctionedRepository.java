package com.hfw.nrc.repository;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.hfw.nrc.domain.NrcHrSanctioned;

/** Explicit @Query, not a derived findByHIdAndDesignation - see NrcHrPostRepository's javadoc for why. */
public interface NrcHrSanctionedRepository extends JpaRepository<NrcHrSanctioned, Integer> {

	@Query(value = "select * from nr.nrc_hr_sanctioned where h_id = :hId and designation = :designation", nativeQuery = true)
	Optional<NrcHrSanctioned> findByHIdAndDesignation(@Param("hId") int hId, @Param("designation") String designation);

	/**
	 * Bulk read for analytics (NrcAnalyticsService#hr/hrDesignationBreakdown) -
	 * deliberately NOT NrcHrPostService#getSanctionedCount in a per-hospital
	 * loop, since that method lazily seeds a sanctioned=1 row on first read;
	 * looping it over every hospital/designation in a district or statewide
	 * analytics view would fire hundreds of insert statements just from
	 * loading a chart. A hospital/designation pair with no row here still
	 * means "sanctioned=1" (the same default getSanctionedCount seeds) - the
	 * caller applies that default in Java, this query just returns what
	 * actually exists.
	 */
	@Query(value = "select h_id, designation, sanctioned_count from nr.nrc_hr_sanctioned where h_id in (:hIds)", nativeQuery = true)
	List<Object[]> findAllByHIdIn(@Param("hIds") List<Integer> hIds);
}
