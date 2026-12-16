package io.mosip.testrig.dslrig.dataprovider.biometric;

import java.io.IOException;
import java.lang.reflect.Method;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import io.mosip.mock.sbi.SBIConstant;
import io.mosip.mock.sbi.exception.SBIException;
import io.mosip.mock.sbi.service.SBIMockService;
import io.mosip.mock.sbi.service.SBIWorker;
import io.mosip.mock.sbi.util.ApplicationPropertyHelper;

/**
 * Mock SBI server that avoids the {@code mock-mds} port-scan leak.
 *
 * <p>{@code SBIMockService.isPortInUse()} opens a client socket for every
 * candidate port and never closes it. Each accepted probe starts a
 * {@code SBIWorker} thread that blocks until the leaked socket is collected.
 * Over a multi-day packet-creator lifetime those sockets and threads push
 * RSS past the container memory limit and kubelet restarts the pod.
 */
public class PacketCreatorMockSbiService extends SBIMockService {

	private static final Logger LOGGER = LoggerFactory.getLogger(PacketCreatorMockSbiService.class);
	private static final int DEFAULT_MIN_PORT = 4501;
	private static final int DEFAULT_MAX_PORT = 4600;
	private static final String DEFAULT_SERVER_ADDRESS = "127.0.0.1";
	private static final int WORKER_THREADS = 32;

	private final ExecutorService workerPool = new ThreadPoolExecutor(
			4,
			WORKER_THREADS,
			60L,
			TimeUnit.SECONDS,
			new LinkedBlockingQueue<>(256),
			r -> {
				Thread t = new Thread(r, "mock-sbi-worker");
				t.setDaemon(true);
				return t;
			},
			new ThreadPoolExecutor.CallerRunsPolicy());

	public PacketCreatorMockSbiService(String purpose, String biometricType, String keystoreFilePath,
			String biometricImageType) {
		super(purpose, biometricType, keystoreFilePath, biometricImageType);
	}

	@Override
	public void run() {
		synchronized (this) {
			this.runningThread = Thread.currentThread();
		}
		try {
			createServerSocket();
			initDeviceHelpers();
			while (!isStopped()) {
				Socket clientSocket = null;
				try {
					clientSocket = this.serverSocket.accept();
				} catch (IOException ex) {
					if (isStopped()) {
						LOGGER.info("SBI Mock Service Stopped.");
						return;
					}
					throw new SBIException(ex.hashCode() + "", "SBI Mock Service Error Accepting Client Connection",
							new Throwable(ex.getLocalizedMessage()));
				}
				workerPool.execute(new SBIWorker(this, clientSocket, getServerPort()));
			}
		} catch (SBIException ex) {
			LOGGER.error("SBI Mock Service Error", ex);
		} catch (Exception ex) {
			LOGGER.error("SBI Mock Service Error", ex);
		} finally {
			setStopped(true);
			shutdownWorkers();
		}
		LOGGER.info("SBI Mock Service Stopped.");
	}

	@Override
	public void createServerSocket() throws SBIException {
		int minPort = parsePort(ApplicationPropertyHelper.getPropertyKeyValue(SBIConstant.MIN_PORT), DEFAULT_MIN_PORT);
		int maxPort = parsePort(ApplicationPropertyHelper.getPropertyKeyValue(SBIConstant.MAX_PORT), DEFAULT_MAX_PORT);
		String address = ApplicationPropertyHelper.getPropertyKeyValue(SBIConstant.SERVER_ADDRESS);
		if (address == null || address.isBlank()) {
			address = DEFAULT_SERVER_ADDRESS;
		}
		try {
			InetAddress addr = InetAddress.getByName(address);
			for (int port = minPort; port <= maxPort; port++) {
				ServerSocket candidate = null;
				try {
					candidate = new ServerSocket();
					candidate.setReuseAddress(true);
					candidate.bind(new InetSocketAddress(addr, port), 50);
					this.serverPort = port;
					this.serverSocket = candidate;
					LOGGER.info("SBI Proxy Service started on port {}", this.serverPort);
					return;
				} catch (IOException bindFailure) {
					if (candidate != null) {
						try {
							candidate.close();
						} catch (IOException closeFailure) {
							LOGGER.debug("Failed to close unbound mock SBI socket on port {}", port, closeFailure);
						}
					}
				}
			}
			throw new IOException("no port available");
		} catch (IOException ex) {
			throw new SBIException(ex.hashCode() + "", "SBI  Proxy Service Cannot open port " + this.serverPort,
					new Throwable(ex.getLocalizedMessage()));
		}
	}

	@Override
	public void stop() throws IOException {
		setStopped(true);
		IOException closeError = null;
		if (this.serverSocket != null && !this.serverSocket.isClosed()) {
			try {
				this.serverSocket.close();
			} catch (IOException ex) {
				closeError = ex;
			}
		}
		if (this.runningThread != null) {
			this.runningThread.interrupt();
		}
		shutdownWorkers();
		if (closeError != null) {
			throw closeError;
		}
	}

	private void initDeviceHelpers() {
		try {
			Method method = SBIMockService.class.getDeclaredMethod("initDeviceHelpers");
			method.setAccessible(true);
			method.invoke(this);
		} catch (ReflectiveOperationException ex) {
			throw new IllegalStateException("Failed to initialize mock SBI device helpers", ex);
		}
	}

	private void shutdownWorkers() {
		workerPool.shutdownNow();
	}

	private static int parsePort(String value, int fallback) {
		if (value == null || value.isBlank()) {
			return fallback;
		}
		try {
			return Integer.parseInt(value.trim());
		} catch (NumberFormatException ex) {
			return fallback;
		}
	}
}
