package com.lancamera.app;

import android.Manifest;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.activity.ComponentActivity;
import androidx.camera.core.CameraSelector;
import androidx.camera.core.ImageAnalysis;
import androidx.camera.core.ImageCapture;
import androidx.camera.core.ImageCaptureException;
import androidx.camera.core.ImageProxy;
import androidx.camera.core.Preview;
import androidx.camera.lifecycle.ProcessCameraProvider;
import androidx.camera.view.PreviewView;
import androidx.core.content.ContextCompat;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.google.zxing.BinaryBitmap;
import com.google.zxing.NotFoundException;
import com.google.zxing.PlanarYUVLuminanceSource;
import com.google.zxing.common.HybridBinarizer;
import com.google.zxing.qrcode.QRCodeReader;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.nio.ByteBuffer;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

public class MainActivity extends ComponentActivity {
    private record Connection(String url, String code) {}

    private final ScheduledExecutorService poll = Executors.newSingleThreadScheduledExecutor();
    private final ExecutorService upload = Executors.newSingleThreadExecutor();
    private final ExecutorService scanner = Executors.newSingleThreadExecutor();
    private final QRCodeReader qrReader = new QRCodeReader();

    private PreviewView preview;
    private EditText address;
    private EditText token;
    private TextView status;
    private ImageCapture capture;
    private volatile Connection connection;
    private volatile boolean active;
    private volatile boolean scanning = true;
    private boolean connected;
    private boolean busy;
    private long nextScanTime;
    private byte[] luminance = new byte[0];

    @Override
    public void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(20, 48, 20, 24);
        ViewCompat.setOnApplyWindowInsetsListener(layout, (view, insets) -> {
            var bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.ime());
            view.setPadding(20 + bars.left, 12 + bars.top, 20 + bars.right, 12 + bars.bottom);
            return insets;
        });

        address = new EditText(this);
        address.setHint("http://PC-IP:8765");
        address.setSingleLine();
        token = new EditText(this);
        token.setHint("Connection code");
        token.setSingleLine();
        layout.addView(address);
        layout.addView(token);

        LinearLayout controls = new LinearLayout(this);
        Button connect = new Button(this);
        connect.setText("Connect / 连接");
        controls.addView(connect, new LinearLayout.LayoutParams(0, -2, 1));
        Button scan = new Button(this);
        scan.setText("Scan QR / 扫码");
        controls.addView(scan, new LinearLayout.LayoutParams(0, -2, 1));
        layout.addView(controls);

        status = new TextView(this);
        status.setText("对准电脑上的配对二维码");
        layout.addView(status);
        preview = new PreviewView(this);
        layout.addView(preview, new LinearLayout.LayoutParams(-1, 0, 1));
        Button shot = new Button(this);
        shot.setText("Capture / 拍照");
        layout.addView(shot);
        setContentView(layout);

        connect.setOnClickListener(view -> {
            String url = address.getText().toString().trim();
            String code = token.getText().toString().trim();
            if (!url.isEmpty() && !url.startsWith("http://")) url = "http://" + url;
            Connection target = parseConnection(url, code);
            if (target == null) {
                status.setText("请检查电脑地址和连接码");
                return;
            }
            connect(target);
        });
        scan.setOnClickListener(view -> {
            connection = null;
            connected = false;
            scanning = true;
            status.setText("对准电脑上的配对二维码");
        });
        shot.setOnClickListener(view -> take());

        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA)
                == PackageManager.PERMISSION_GRANTED) {
            startCamera();
        } else {
            requestPermissions(new String[]{Manifest.permission.CAMERA}, 1);
        }
        poll.scheduleWithFixedDelay(this::pollForCapture, 0, 500, TimeUnit.MILLISECONDS);
    }

    private static Connection parseConnection(String url, String code) {
        if (url == null || code == null || !code.matches("[0-9a-fA-F]{8}")) return null;
        try {
            URI endpoint = URI.create(url);
            String path = endpoint.getRawPath();
            if (!"http".equals(endpoint.getScheme()) || endpoint.getHost() == null
                    || endpoint.getRawUserInfo() != null || endpoint.getRawQuery() != null
                    || endpoint.getRawFragment() != null
                    || (path != null && !path.isEmpty() && !path.equals("/"))) return null;
            return new Connection("http://" + endpoint.getRawAuthority(), code);
        } catch (IllegalArgumentException invalidUrl) {
            return null;
        }
    }

    private void connect(Connection target) {
        scanning = false;
        connected = false;
        connection = target;
        status.setText("Connecting... / 正在连接");
    }

    private void pollForCapture() {
        Connection target = connection;
        if (!active || target == null) return;
        try {
            HttpURLConnection request = request(target, "/poll");
            boolean trigger;
            try {
                checkResponse(request);
                try (InputStream input = request.getInputStream()) {
                    trigger = input.read() == '1';
                }
            } finally {
                request.disconnect();
            }
            runOnUiThread(() -> {
                if (!active || connection != target) return;
                if (!connected) {
                    connected = true;
                    status.setText("Connected / 已连接");
                }
                if (trigger) take();
            });
        } catch (IOException error) {
            runOnUiThread(() -> {
                if (!active || connection != target) return;
                connected = false;
                status.setText("Connection error / 连接失败: " + error.getMessage());
            });
        }
    }

    private static HttpURLConnection request(Connection target, String path) throws IOException {
        var request = (HttpURLConnection) URI.create(target.url() + path).toURL().openConnection();
        request.setConnectTimeout(2500);
        request.setReadTimeout(5000);
        request.setInstanceFollowRedirects(false);
        request.setRequestProperty("X-Token", target.code());
        return request;
    }

    private static void checkResponse(HttpURLConnection request) throws IOException {
        int code = request.getResponseCode();
        if (code != 200) throw new IOException("HTTP " + code);
    }

    private void startCamera() {
        var future = ProcessCameraProvider.getInstance(this);
        future.addListener(() -> {
            if (isDestroyed()) return;
            try {
                var provider = future.get();
                var cameraPreview = new Preview.Builder().build();
                cameraPreview.setSurfaceProvider(preview.getSurfaceProvider());
                capture = new ImageCapture.Builder()
                        .setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY)
                        .setJpegQuality(95).build();
                var analysis = new ImageAnalysis.Builder()
                        .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST).build();
                analysis.setAnalyzer(scanner, this::scanFrame);
                provider.bindToLifecycle(this, CameraSelector.DEFAULT_BACK_CAMERA,
                        cameraPreview, capture, analysis);
            } catch (Exception error) {
                capture = null;
                status.setText(error.toString());
            }
        }, ContextCompat.getMainExecutor(this));
    }

    private void scanFrame(ImageProxy image) {
        try {
            if (!active || !scanning || SystemClock.elapsedRealtime() < nextScanTime) return;
            nextScanTime = SystemClock.elapsedRealtime() + 160;

            int width = image.getWidth();
            int height = image.getHeight();
            var plane = image.getPlanes()[0];
            ByteBuffer buffer = plane.getBuffer();
            if (luminance.length != width * height) luminance = new byte[width * height];
            for (int y = 0; y < height; y++) {
                buffer.position(y * plane.getRowStride());
                buffer.get(luminance, y * width, width);
            }
            var source = new PlanarYUVLuminanceSource(
                    luminance, width, height, 0, 0, width, height, false);
            String text = qrReader.decode(new BinaryBitmap(new HybridBinarizer(source))).getText();
            Uri uri = Uri.parse(text);
            if (!"lancamera".equals(uri.getScheme()) || !"pair".equals(uri.getEncodedAuthority())
                    || !uri.isHierarchical() || !"".equals(uri.getPath())) return;
            Connection target = parseConnection(uri.getQueryParameter("url"), uri.getQueryParameter("code"));
            if (target != null) runOnUiThread(() -> {
                if (!active || !scanning) return;
                address.setText(target.url());
                token.setText(target.code());
                connect(target);
            });
        } catch (NotFoundException | com.google.zxing.ChecksumException
                | com.google.zxing.FormatException ignored) {
            // Most camera frames do not contain a readable QR code.
        } finally {
            image.close();
        }
    }

    private void take() {
        Connection target = connection;
        if (!active || busy || capture == null || target == null || !connected) return;
        if (preview.getDisplay() == null) return;
        busy = true;
        capture.setTargetRotation(preview.getDisplay().getRotation());
        capture.takePicture(ContextCompat.getMainExecutor(this), new ImageCapture.OnImageCapturedCallback() {
            @Override
            public void onCaptureSuccess(ImageProxy image) {
                try {
                    ByteBuffer buffer = image.getPlanes()[0].getBuffer();
                    byte[] bytes = new byte[buffer.remaining()];
                    buffer.get(bytes);
                    if (!isDestroyed()) upload.execute(() -> sendPhoto(target, bytes));
                } finally {
                    image.close();
                }
            }

            @Override
            public void onError(ImageCaptureException error) {
                busy = false;
                if (connection == target) status.setText(error.toString());
            }
        });
    }

    private void sendPhoto(Connection target, byte[] bytes) {
        String message;
        try {
            HttpURLConnection request = request(target, "/photo");
            try {
                request.setRequestMethod("POST");
                request.setDoOutput(true);
                request.setFixedLengthStreamingMode(bytes.length);
                request.setRequestProperty("Content-Type", "image/jpeg");
                try (OutputStream output = request.getOutputStream()) {
                    output.write(bytes);
                }
                checkResponse(request);
                message = "Saved on PC / 电脑已保存";
            } finally {
                request.disconnect();
            }
        } catch (IOException error) {
            message = error.toString();
        }
        String result = message;
        runOnUiThread(() -> {
            busy = false;
            if (connection == target) status.setText(result);
        });
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grants) {
        super.onRequestPermissionsResult(requestCode, permissions, grants);
        if (requestCode == 1 && grants.length > 0 && grants[0] == PackageManager.PERMISSION_GRANTED) {
            startCamera();
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        active = true;
    }

    @Override
    protected void onPause() {
        active = false;
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        poll.shutdownNow();
        upload.shutdownNow();
        scanner.shutdownNow();
        super.onDestroy();
    }
}

