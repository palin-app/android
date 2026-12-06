#[cfg(feature = "migration-oracle")]
pub mod authentication;
#[cfg(feature = "migration-oracle")]
pub mod campaign;
#[cfg(feature = "migration-oracle")]
pub mod campaign_catalog;
#[cfg(feature = "migration-oracle")]
pub mod essential;
pub mod promotion;
#[cfg(all(target_os = "android", feature = "migration-oracle"))]
mod android_patterns;
#[cfg(all(target_os = "android", feature = "migration-oracle"))]
mod authentication_oracle;
#[cfg(all(target_os = "android", feature = "migration-oracle"))]
mod authentication_patterns;
#[cfg(all(target_os = "android", feature = "migration-oracle"))]
mod campaign_oracle;
#[cfg(all(target_os = "android", feature = "migration-oracle"))]
mod essential_oracle;
#[cfg(all(target_os = "android", feature = "migration-oracle"))]
mod essential_patterns;
#[cfg(target_os = "android")]
mod persian;

#[cfg(target_os = "android")]
mod android;
