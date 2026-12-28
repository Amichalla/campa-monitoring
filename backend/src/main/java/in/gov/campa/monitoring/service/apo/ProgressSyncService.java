package in.gov.campa.monitoring.service.apo;

import java.util.List;

import in.gov.campa.monitoring.dto.apo.ApoDtos.SyncRequestResult;
import in.gov.campa.monitoring.dto.apo.ApoDtos.SyncRunView;
import in.gov.campa.monitoring.dto.apo.ApoDtos.SyncStatusView;

/** State-wise PARIVESH progress synchronisation (filter first, then bulk upsert), queued and run by the job worker. */
public interface ProgressSyncService {

    /** Queues a synchronisation of the state (idempotent: an already queued/running state is not queued twice). */
    SyncRequestResult request(int stateId, String trigger, Long actorId);

    SyncStatusView status(int stateId);

    List<SyncStatusView> statuses();

    List<SyncRunView> runs(int stateId);

    /** States with due or orphaned synchronisations (worker polling). */
    List<Integer> claimable(int limit);

    /** Claims the state's synchronisation and runs it in the calling thread. @return false when another worker owns it. */
    boolean process(int stateId, String workerId);
}
