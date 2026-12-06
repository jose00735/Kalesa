//! How hard downloads try: connections, chunk size, timeouts, backoff.

use serde::{Deserialize, Serialize};
use std::time::Duration;


#[derive(Debug, Clone, Serialize, Deserialize, PartialEq)]
#[serde(default)]
pub struct DownloadSettings {
    /// Parallel connections per file. Several connections keep throughput up when
    /// packet loss makes each single TCP stream crawl.
    pub connections: usize,
    /// A file is split into chunks of this size; progress is tracked per chunk.
    pub chunk_mib: u64,
    /// Abort a connection that delivers no bytes for this long, then retry.
    pub stall_timeout_secs: u64,
    pub connect_timeout_secs: u64,
    /// Durable checkpoint at least every this many MiB per connection.
    pub checkpoint_mib: u64,
    /// Backoff between retries grows up to this cap.
    pub max_backoff_secs: u64,
    /// Stop after this many failures in a row with no progress. `None` (default) means
    /// keep retrying until cancelled: the download waits out the outage and continues.
    pub give_up_after: Option<u32>,
}

impl Default for DownloadSettings {
    fn default() -> Self {
        Self {
            connections: 4,
            chunk_mib: 16,
            stall_timeout_secs: 30,
            connect_timeout_secs: 15,
            checkpoint_mib: 4,
            max_backoff_secs: 60,
            give_up_after: None,
        }
    }
}

impl DownloadSettings {
    pub fn chunk_size(&self) -> u64 {
        self.chunk_mib.clamp(1, 1024) * 1024 * 1024
    }
    pub fn stall_timeout(&self) -> Duration {
        Duration::from_secs(self.stall_timeout_secs.max(1))
    }
    pub fn connect_timeout(&self) -> Duration {
        Duration::from_secs(self.connect_timeout_secs.max(1))
    }
    pub fn max_backoff(&self) -> Duration {
        Duration::from_secs(self.max_backoff_secs.max(1))
    }
    pub fn checkpoint_bytes(&self) -> u64 {
        self.checkpoint_mib.clamp(1, 256) * 1024 * 1024
    }
}
