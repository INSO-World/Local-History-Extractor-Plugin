package com.github.skrumpey.localhistoryextractor;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.intellij.diff.DiffManager;
import com.intellij.diff.DiffRequestPanel;
import com.intellij.diff.contents.DiffContent;
import com.intellij.diff.contents.DocumentContent;
import com.intellij.diff.requests.SimpleDiffRequest;
import com.intellij.history.core.revisions.ChangeRevision;
import com.intellij.history.core.revisions.Revision;
import com.intellij.openapi.Disposable;
import com.intellij.openapi.fileChooser.FileChooser;
import com.intellij.openapi.fileChooser.FileChooserFactory;
import com.intellij.openapi.fileChooser.FileSaverDescriptor;
import com.intellij.openapi.fileChooser.FileSaverDialog;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.DialogWrapper;
import com.intellij.openapi.ui.Messages;
import com.intellij.openapi.util.Disposer;
import com.intellij.openapi.vfs.VirtualFileWrapper;
import com.intellij.openapi.wm.WindowManager;
import com.intellij.ui.components.JBPanel;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import javax.swing.*;
import java.awt.*;
import java.io.File;
import java.io.FileWriter;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;

public class CustomLocalHistoryDialog extends DialogWrapper {

    private final Project project;
    private final List<SimpleDiffRequest> requests;
    private final DiffRequestPanel requestPanel;
    private final Disposable parentDisposable;
    private final List<Revision> selectedRevisions;
    private int currentIndex = 0;

    public CustomLocalHistoryDialog(@Nullable Project project, List<SimpleDiffRequest> requests, List<Revision> selectedRevisions) {
        super(project);
        this.project = project;
        this.requests = requests;
        this.selectedRevisions = selectedRevisions;
        this.parentDisposable = Disposer.newDisposable();
        this.requestPanel = DiffManager.getInstance().createRequestPanel(project, parentDisposable, null);
        setTitle("Custom Local History");
        init();
    }

    @Override
    protected @Nullable JComponent createCenterPanel() {
        JBPanel<?> panel = new JBPanel<>(new BorderLayout());
        if (!requests.isEmpty()) {
            requestPanel.setRequest(requests.get(currentIndex));
        }
        panel.add(requestPanel.getComponent(), BorderLayout.CENTER);
        return panel;
    }

    @Override
    protected @NotNull JPanel createSouthPanel() {
        JPanel panel = new JPanel(new FlowLayout(FlowLayout.RIGHT));

        JButton prevButton = new JButton("Previous");
        JButton nextButton = new JButton("Next");
        JButton extractButton = new JButton("Extract This Revision");
        JButton extractAllButton = new JButton("Extract entire Local History");

        prevButton.addActionListener(e -> showDiff(currentIndex - 1));
        nextButton.addActionListener(e -> showDiff(currentIndex + 1));

        extractButton.addActionListener(e -> {
            JsonArray jsonArray = getJsonElements(currentIndex);
            saveJsonToFile(jsonArray, "local_history.json");
        });

        extractAllButton.addActionListener(e -> {
            JsonArray jsonArray = new JsonArray();
            for (int i = 0; i < requests.size(); i++) {
                jsonArray.add(getJsonElements(i));
            }
            saveJsonToFile(jsonArray, "local_history.json");
        });
        panel.add(prevButton);
        panel.add(nextButton);
        panel.add(extractButton);
        panel.add(extractAllButton);
        return panel;
    }

    private JsonArray getJsonElements(int currentIndex) {
        JsonObject jsonObject = new JsonObject();
        SimpleDiffRequest currentRequest = requests.get(currentIndex);
        String type = "CONTENT_EDIT";
        String label = "";
        long timestamp;

        if (currentIndex == 0) {
            type = "LIVE_HEAD";
            timestamp = System.currentTimeMillis();
        } else {

            Revision currentRev = selectedRevisions.get(currentIndex - 1);
            timestamp = currentRev.getTimestamp();
            label = (currentRev.getLabel() != null) ? currentRev.getLabel() : "";

            if (currentRev instanceof ChangeRevision) {
                var affected = currentRev.getAffectedFileNames();
                if (((DocumentContent) currentRequest.getContents().get(0)).getDocument().getText().isEmpty()) {
                    type = "CLASS_CREATION";
                } else if (affected != null && affected.first.size() > 1) {
                    type = "STRUCTURAL_REFACTOR";
                } else if (currentRev.getLabel() != null) {
                    type = "LABEL_ADD";
                } else {
                    type = "CONTENT_EDIT";
                }
            }
        }

        jsonObject.addProperty("changeIndex", currentIndex + 1);
        jsonObject.addProperty("timestamp", java.time.Instant.ofEpochMilli(timestamp).toString());
        jsonObject.addProperty("changeType", type);
        jsonObject.addProperty("userLabel", label);

        String leftText = ((DocumentContent) currentRequest.getContents().get(0)).getDocument().getText();
        String rightText = ((DocumentContent) currentRequest.getContents().get(1)).getDocument().getText();
        jsonObject.addProperty("before", leftText);
        jsonObject.addProperty("after", rightText);
        JsonArray jsonArray = new JsonArray();
        jsonArray.add(jsonObject);
        return jsonArray;
    }

    private void saveJsonToFile(JsonArray jsonArray, String defaultFileName) {
        FileSaverDescriptor descriptor = new FileSaverDescriptor("Local History File", "Export Local history as json", "json");
        FileSaverDialog dialog = FileChooserFactory.getInstance().createSaveFileDialog(descriptor, project);

        VirtualFileWrapper save = dialog.save(Path.of(project.getBasePath()), defaultFileName);

        if (save != null) {
            File file = save.getFile();
            try (FileWriter writer = new FileWriter(file)) {
                new GsonBuilder().setPrettyPrinting().create().toJson(jsonArray, writer);
                writer.flush();
                Messages.showInfoMessage(project, "Local History saved to: \n" + file.getAbsolutePath(), "Success");
            } catch (IOException ex) {
                ex.printStackTrace();
                Messages.showInfoMessage(project, "Failed to save local history:\n" + ex.getMessage(), "Failed");
            }
        } else {
            Messages.showWarningDialog(project, "Save was cancelled or invalid path selected!", "Save Cancelled");
        }
    }

    private void showDiff(int idx) {
        if (idx >= 0 && idx < requests.size()) {
            currentIndex = idx;
            requestPanel.setRequest(requests.get(currentIndex));
        }
    }

    @Override
    protected void dispose() {
        super.dispose();
        Disposer.dispose(parentDisposable);
    }

    public static void show(Project project, List<SimpleDiffRequest> requests, List<Revision> relevantRevisions) {
        new CustomLocalHistoryDialog(project, requests, relevantRevisions).show();
    }
}
