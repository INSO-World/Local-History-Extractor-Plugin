package com.github.skrumpey.localhistoryextractor;

import com.intellij.diff.DiffContentFactory;
import com.intellij.diff.DiffDialogHints;
import com.intellij.diff.DiffManager;
import com.intellij.diff.chains.DiffRequestChain;
import com.intellij.diff.chains.SimpleDiffRequestChain;
import com.intellij.diff.contents.DiffContent;
import com.intellij.diff.requests.SimpleDiffRequest;
import com.intellij.diff.util.DiffUtil;
import com.intellij.history.core.ChangeAndPathProcessor;
import com.intellij.history.core.HistoryPathFilter;
import com.intellij.history.core.LocalHistoryFacade;
import com.intellij.history.core.LocalHistoryFacadeKt;
import com.intellij.history.core.LocalHistoryStorage;
import com.intellij.history.core.RevisionsCollector;
import com.intellij.history.core.changes.ChangeSet;
import com.intellij.history.core.revisions.ChangeRevision;
import com.intellij.history.core.revisions.Difference;
import com.intellij.history.core.revisions.Revision;
import com.intellij.history.core.tree.RootEntry;
import com.intellij.history.integration.IdeaGateway;
import com.intellij.history.integration.LocalHistoryActionImpl;
import com.intellij.history.integration.LocalHistoryEx;
import com.intellij.history.integration.LocalHistoryImpl;
import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.history.*;
import com.intellij.openapi.actionSystem.CommonDataKeys;
import com.intellij.openapi.actionSystem.PlatformDataKeys;
import com.intellij.openapi.fileEditor.FileDocumentManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.Messages;
import com.intellij.openapi.vcs.AbstractVcs;
import com.intellij.openapi.vcs.AbstractVcsHelper;
import com.intellij.openapi.vcs.VcsException;
import com.intellij.openapi.vcs.changes.Change;
import com.intellij.openapi.vfs.VfsUtil;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.search.PsiSearchScopeUtil;
import kotlin.OptIn;
import kotlin.Unit;
import kotlin.jvm.functions.Function1;
import org.apache.ivy.core.search.RevisionEntry;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.ApiStatus;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.stream.Collectors;


public class ExtractorClass extends AnAction {
    @Override
    public void actionPerformed(@NotNull AnActionEvent anActionEvent) {
        String selectedFilePath = anActionEvent.getData(CommonDataKeys.VIRTUAL_FILE).getPath().replace("\\", "/");
        Project project = anActionEvent.getProject();
        VirtualFile fileOrDir = anActionEvent.getData(CommonDataKeys.VIRTUAL_FILE);
        if (fileOrDir == null) return;
        if (fileOrDir.isDirectory()) {
            if (Messages.showYesNoDialog(project, "You have selected a directory to extract. Do you want to extract the Local History of all files and subfolders?", "Batch History Extraction", Messages.getQuestionIcon()) != Messages.YES) {
                return;
            }
            ;
        }
        System.out.println("Project File " + project.getProjectFile());
        System.out.println("project file path " + project.getProjectFile().getPath());
        System.out.println("Project base path " + project.getBasePath());

        FileDocumentManager.getInstance().saveAllDocuments();
        LocalHistoryImpl.getInstanceImpl().getFacade().forceBeginChangeSet();
        IdeaGateway.getInstance().registerUnsavedDocuments(LocalHistoryImpl.getInstanceImpl().getFacade());
        List<Revision> relevantRevisions = new ArrayList<>(RevisionsCollector.collect(LocalHistoryImpl.getInstanceImpl().getFacade(), IdeaGateway.getInstance().createTransientRootEntry(), selectedFilePath, project.getLocationHash()));
        if (relevantRevisions.isEmpty()) return;
        System.out.println(relevantRevisions);

        List<SimpleDiffRequest> requests = new ArrayList<>();

        if (!fileOrDir.isDirectory()) {
            VirtualFile virtualFile = anActionEvent.getData(CommonDataKeys.VIRTUAL_FILE);
            String currentFileContent = null;
            try {
                assert virtualFile != null;
                currentFileContent = new String(virtualFile.contentsToByteArray());
            } catch (IOException e) {
                throw new RuntimeException(e);
            }

            DiffContent liveContent = DiffContentFactory.getInstance().create(project, currentFileContent);

            byte[] historyBytes = relevantRevisions.get(0).findEntry().getContent().getBytes();
            String historyText = new String(historyBytes, StandardCharsets.UTF_8);
            DiffContent lastHistoryContent = DiffContentFactory.getInstance().create(project, historyText);

            SimpleDiffRequest currentStateRequest = new SimpleDiffRequest(
                    "Current Unsaved Changes",
                    lastHistoryContent,
                    liveContent,
                    "Last History Entry",
                    "Live Editor"
            );
            requests.addFirst(currentStateRequest);
        }

        for (int i = 0; i < relevantRevisions.size() - 1; i++) {
            System.out.println("Timestamp of first rev: " + new Date(relevantRevisions.get(i).getTimestamp()));
            System.out.println("Timestamp of second rev: " + new Date(relevantRevisions.get(i + 1).getTimestamp()));

            List<Difference> differences = Revision.getDifferencesBetween(relevantRevisions.get(i + 1), relevantRevisions.get(i));
            for (Difference difference : differences) {
                try {
                    var leftRev = difference.getLeftContentRevision(IdeaGateway.getInstance());
                    var rightRev = difference.getRightContentRevision(IdeaGateway.getInstance());

                    String rawLeft = (leftRev != null) ? leftRev.getContent() : "";
                    String rawRight = (rightRev != null) ? rightRev.getContent() : "";

                    String leftText = (rawLeft != null) ? rawLeft : "";
                    String rightText = (rawRight != null) ? rawRight : "";

                    DiffContent leftContent = DiffContentFactory.getInstance().create(project, leftText);
                    DiffContent rightContent = DiffContentFactory.getInstance().create(project, rightText);


                    SimpleDiffRequest request = new SimpleDiffRequest(
                            "Change " + (i + 1) + ": " + new Date(relevantRevisions.get(i).getTimestamp()),
                            leftContent, rightContent, "Before", "After"
                    );
                    requests.add(request);
                } catch (VcsException e) {
                    throw new RuntimeException(e);
                }

            }
        }
        CustomLocalHistoryDialog.show(project, requests, relevantRevisions);
    }
}
