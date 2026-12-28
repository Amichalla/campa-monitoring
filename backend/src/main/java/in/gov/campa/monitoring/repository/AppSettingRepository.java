package in.gov.campa.monitoring.repository;

import org.springframework.data.jpa.repository.JpaRepository;

import in.gov.campa.monitoring.jpa.AppSetting;

public interface AppSettingRepository extends JpaRepository<AppSetting, String> { 
}
