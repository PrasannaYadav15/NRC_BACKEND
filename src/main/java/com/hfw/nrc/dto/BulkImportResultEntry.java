package com.hfw.nrc.dto;

/** One output row of HospitalBulkImportService#run - what actually happened for one plan entry. */
public class BulkImportResultEntry {

	private int hId;
	private String action;
	private String name;
	private String username;
	private String plaintextPassword;
	private Integer districtId;
	private Integer talukaId;

	public int getHId() { return hId; }
	public void setHId(int hId) { this.hId = hId; }

	public String getAction() { return action; }
	public void setAction(String action) { this.action = action; }

	public String getName() { return name; }
	public void setName(String name) { this.name = name; }

	public String getUsername() { return username; }
	public void setUsername(String username) { this.username = username; }

	public String getPlaintextPassword() { return plaintextPassword; }
	public void setPlaintextPassword(String plaintextPassword) { this.plaintextPassword = plaintextPassword; }

	public Integer getDistrictId() { return districtId; }
	public void setDistrictId(Integer districtId) { this.districtId = districtId; }

	public Integer getTalukaId() { return talukaId; }
	public void setTalukaId(Integer talukaId) { this.talukaId = talukaId; }
}
