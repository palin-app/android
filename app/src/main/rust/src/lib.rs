#[cfg(feature = "migration-oracle")]
pub mod authentication;
pub mod promotion;
#[cfg(all(target_os = "android", feature = "migration-oracle"))]
mod android_patterns;
#[cfg(all(target_os = "android", feature = "migration-oracle"))]
mod authentication_oracle;
#[cfg(all(target_os = "android", feature = "migration-oracle"))]
mod authentication_patterns;
#[cfg(target_os = "android")]
mod persian;

#[cfg(target_os = "android")]
mod android;
