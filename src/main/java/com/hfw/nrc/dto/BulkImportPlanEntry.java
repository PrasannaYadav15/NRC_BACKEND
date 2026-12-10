package com.hfw.nrc.dto;

/**
 * One row of the one-time "144 Talukas and 39 District list.xlsx" master-data
 * reconciliation (bulk_import_plan.json resource) - see HospitalBulkImportService.
 * Not part of any ongoing API shape; this DTO only exists to deserialize that
 * bundled resource.
 */
public class BulkImportPlanEntry {

	private String type; // TALUKA / DISTRICT
	private Integer districtId;
	private Integer talukaId;
	private String facilityName;
	private String action; // UPDATE / CREATE / DEACTIVATE
	private Integer existingHId;
	private String name;
	private String usernameSlug;

	public String getType() { return type; }
	public void setType(String type) { this.type = type; }

	public Integer getDistrictId() { return districtId; }
	public void setDistrictId(Integer districtId) { this.districtId = districtId; }

	public Integer getTalukaId() { return talukaId; }
	public void setTalukaId(Integer talukaId) { this.talukaId = talukaId; }

	public String getFacilityName() { return facilityName; }
	public void setFacilityName(String facilityName) { this.facilityName = facilityName; }

	public String getAction() { return action; }
	public void setAction(String action) { this.action = action; }

	public Integer getExistingHId() { return existingHId; }
	public void setExistingHId(Integer existingHId) { this.existingHId = existingHId; }

	public String getName() { return name; }
	public void setName(String name) { this.name = name; }

	public String getUsernameSlug() { return usernameSlug; }
	public void setUsernameSlug(String usernameSlug) { this.usernameSlug = usernameSlug; }
}
