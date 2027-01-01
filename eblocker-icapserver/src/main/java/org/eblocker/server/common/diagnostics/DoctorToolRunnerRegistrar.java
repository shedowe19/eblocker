package org.eblocker.server.common.diagnostics;

import com.google.inject.Inject;
import com.google.inject.Singleton;
import com.google.inject.name.Named;
import org.eblocker.server.common.data.systemstatus.SubSystem;
import org.eblocker.server.common.developer.DeveloperDnsQueryService;
import org.eblocker.server.common.developer.DeveloperPrivilegedService;
import org.eblocker.server.common.developer.DeveloperSystemInfo;
import org.eblocker.server.common.recorder.DomainRequestRecorder;
import org.eblocker.server.common.squid.SquidWarningService;
import org.eblocker.server.common.startup.SubSystemInit;
import org.eblocker.server.common.startup.SubSystemService;
import org.eblocker.server.http.service.DeviceService;
import org.eblocker.server.http.service.DiagnosticsReportService;
import org.eblocker.server.http.service.DoctorService;
import org.eblocker.server.http.service.RecordingService;

import java.time.Clock;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;

/**
 * Registers the P2 (#98) Doctor tool runners with {@link DiagnosticRunService}.
 * TOR_PROBE (#92) and DEVICE_ANALYSIS (#99) intentionally stay P0 placeholder
 * runs; no runner is registered for them.
 */
@Singleton
@SubSystemService(value = SubSystem.EVENT_LISTENER, initPriority = 10, allowUninitializedCalls = true)
public class DoctorToolRunnerRegistrar {

    private final DiagnosticRunService runService;
    private final DeveloperPrivilegedService privilegedService;
    private final DeveloperDnsQueryService dnsQueryService;
    private final DoctorService doctorService;
    private final DiagnosticsReportService reportService;
    private final RecordingService recordingService;
    private final DeviceService deviceService;
    private final DomainRequestRecorder domainRequestRecorder;
    private final SquidWarningService squidWarningService;
    private final Clock clock;
    private final int defaultRecordingSizeLimitMb;
    private final Executor executor;
    private final Object lock = new Object();
    private boolean registered;

    @Inject
    public DoctorToolRunnerRegistrar(DiagnosticRunService runService,
                                     DeveloperPrivilegedService privilegedService,
                                     DeveloperDnsQueryService dnsQueryService,
                                     DoctorService doctorService,
                                     DiagnosticsReportService reportService,
                                     RecordingService recordingService,
                                     DeviceService deviceService,
                                     DomainRequestRecorder domainRequestRecorder,
                                     SquidWarningService squidWarningService,
                                     Clock clock,
                                     @Named("recording.default.size") int defaultRecordingSizeLimitMb) {
        this(runService, privilegedService, dnsQueryService, doctorService, reportService,
                recordingService, deviceService, domainRequestRecorder, squidWarningService, clock,
                defaultRecordingSizeLimitMb, Executors.newCachedThreadPool(runnable -> {
                    Thread thread = new Thread(runnable, "doctor-tool-runner");
                    thread.setDaemon(true);
                    return thread;
                }));
    }

    public DoctorToolRunnerRegistrar(DiagnosticRunService runService,
                                     DeveloperPrivilegedService privilegedService,
                                     DeveloperDnsQueryService dnsQueryService,
                                     DoctorService doctorService,
                                     DiagnosticsReportService reportService,
                                     RecordingService recordingService,
                                     DeviceService deviceService,
                                     DomainRequestRecorder domainRequestRecorder,
                                     SquidWarningService squidWarningService,
                                     Clock clock,
                                     int defaultRecordingSizeLimitMb,
                                     Executor executor) {
        this.runService = runService;
        this.privilegedService = privilegedService;
        this.dnsQueryService = dnsQueryService;
        this.doctorService = doctorService;
        this.reportService = reportService;
        this.recordingService = recordingService;
        this.deviceService = deviceService;
        this.domainRequestRecorder = domainRequestRecorder;
        this.squidWarningService = squidWarningService;
        this.clock = clock;
        this.defaultRecordingSizeLimitMb = defaultRecordingSizeLimitMb;
        this.executor = executor;
    }

    @SubSystemInit
    public void init() {
        synchronized (lock) {
            if (registered) {
                return;
            }
            registered = true;
            DoctorCommandToolRunner commandRunner = new DoctorCommandToolRunner(
                    runService, privilegedService, dnsQueryService, executor, clock);
            runService.registerRunner(DiagnosticToolRegistry.PING, commandRunner);
            runService.registerRunner(DiagnosticToolRegistry.TRACEROUTE, commandRunner);
            runService.registerRunner(DiagnosticToolRegistry.DNS_QUERY, commandRunner);

            DoctorSnapshotToolRunner snapshotRunner = new DoctorSnapshotToolRunner(
                    runService, doctorService, squidWarningService, DeveloperSystemInfo::collect, clock, executor);
            runService.registerRunner(DiagnosticToolRegistry.SYSTEM_INFO, snapshotRunner);
            runService.registerRunner(DiagnosticToolRegistry.DOCTOR_DIAGNOSIS, snapshotRunner);
            runService.registerRunner(DiagnosticToolRegistry.SSL_ERROR_RECORDING, snapshotRunner);

            runService.registerRunner(DiagnosticToolRegistry.DIAGNOSTICS_REPORT,
                    new DoctorReportToolRunner(runService, reportService));
            runService.registerRunner(DiagnosticToolRegistry.MANUAL_RECORDING,
                    new DoctorManualRecordingToolRunner(recordingService, clock, defaultRecordingSizeLimitMb));
            runService.registerRunner(DiagnosticToolRegistry.PF_DOMAIN_RECORDING,
                    new DoctorPfRecordingToolRunner(deviceService, domainRequestRecorder, clock));
        }
    }
}
