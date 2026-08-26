package com.oldpix.open.beta;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.ImageView;
import android.widget.ProgressBar;
import android.widget.TextView;

import java.io.File;

public class DownloadAdapter extends BaseAdapter {

    @Override
    public int getCount() {
        return DownloadManager.get().getItems().size();
    }

    @Override
    public Object getItem(int position) {
        return DownloadManager.get().getItems().get(position);
    }

    @Override
    public long getItemId(int position) {
        return position;
    }

    @Override
    public View getView(int position, View convertView, ViewGroup parent) {
        ViewHolder holder;
        if (convertView == null) {
            convertView = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_download, parent, false);
            holder = new ViewHolder();
            holder.thumb = (ImageView) convertView.findViewById(R.id.thumb);
            holder.fileName = (TextView) convertView.findViewById(R.id.file_name);
            holder.status = (TextView) convertView.findViewById(R.id.status);
            holder.progress = (ProgressBar) convertView.findViewById(R.id.progress);
            convertView.setTag(holder);
        } else {
            holder = (ViewHolder) convertView.getTag();
        }

        DownloadManager.Item item = DownloadManager.get().getItems().get(position);
        holder.fileName.setText(item.fileName);
        holder.status.setText(item.status);
        holder.progress.setMax(100);
        holder.progress.setProgress(item.progress);
        if (item.done && item.file != null && item.file.exists()) {
            ImageLoader.loadLocal(item.file, holder.thumb);
        } else {
            ImageLoader.loadThumb(item.url, holder.thumb);
        }
        return convertView;
    }

    private static class ViewHolder {
        ImageView thumb;
        TextView fileName;
        TextView status;
        ProgressBar progress;
    }
}
