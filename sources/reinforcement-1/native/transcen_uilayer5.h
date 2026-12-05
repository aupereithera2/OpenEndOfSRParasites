#ifndef TRANSCEN_UILAYER5_H
#define TRANSCEN_UILAYER5_H

#ifdef _WIN32
#include <windows.h>
#endif

#define TUIC5_MAGIC 0x35435554u
#define TUIC5_VERSION 1
#define TUIC5_HEADER_BYTES 4096
#define TUIC5_MAX_VERTICES 16384
#define TUIC5_MAX_SKIN_WIDTH 256
#define TUIC5_MAX_SKIN_HEIGHT 256
#define TUIC5_SKIN_BYTES (TUIC5_MAX_SKIN_WIDTH*TUIC5_MAX_SKIN_HEIGHT*4)
#define TUIC5_VERTEX_BYTES (TUIC5_MAX_VERTICES*6*4)
#define TUIC5_MAPPING_BYTES (TUIC5_HEADER_BYTES + TUIC5_SKIN_BYTES + TUIC5_VERTEX_BYTES)

#define TUIC5_STATUS_MAPPING 0x0001
#define TUIC5_STATUS_HOST 0x0002
#define TUIC5_STATUS_INJECTED 0x0004
#define TUIC5_STATUS_WINDOW 0x0008
#define TUIC5_STATUS_BAND 0x0010
#define TUIC5_STATUS_LAYERED 0x0020
#define TUIC5_STATUS_FRAME 0x0040
#define TUIC5_STATUS_UIAACCESS 0x0080
#define TUIC5_STATUS_HOST_HIDDEN 0x0100
#define TUIC5_STATUS_HIDDEN 0x0200
#define TUIC5_STATUS_ERROR 0x0400
#define TUIC5_STATUS_ALIVE 0x0800

#define TUIC5_STYLE_BRACKETS 0x0001
#define TUIC5_STYLE_LABEL 0x0002
#define TUIC5_STYLE_RIM 0x0004
#define TUIC5_STYLE_SCAN 0x0008
#define TUIC5_STYLE_DEFAULT (TUIC5_STYLE_BRACKETS|TUIC5_STYLE_LABEL|TUIC5_STYLE_RIM|TUIC5_STYLE_SCAN)

typedef struct Tuic5Header
{
    volatile LONG magic;
    volatile LONG version;
    volatile LONG sequence;
    volatile LONG visible;
    volatile LONG width;
    volatile LONG height;
    volatile LONG originX;
    volatile LONG originY;
    volatile LONG vertexCount;
    volatile LONG skinWidth;
    volatile LONG skinHeight;
    volatile LONG skinRevision;
    volatile LONG style;
    volatile LONG frame;
    volatile LONG gamePid;
    volatile LONG gameWindow;
    volatile LONG status;
    volatile LONG uiaccess;
    volatile LONG integrity;
    volatile LONG elevation;
    volatile LONG band;
    volatile LONG payloadFrames;
    volatile LONG hostPid;
    volatile LONG lastError;
    volatile LONG windowLow;
    volatile LONG windowHigh;
    volatile LONG windowVisible;
    volatile LONG hostWindowsHidden;
    volatile LONG reserved[6];
} Tuic5Header;

#define TUIC5_SKIN_OFFSET TUIC5_HEADER_BYTES
#define TUIC5_VERTEX_OFFSET (TUIC5_HEADER_BYTES + TUIC5_SKIN_BYTES)
#define TUIC5_VERTEX_FLOATS (TUIC5_MAX_VERTICES*6)

#ifdef TUIC5_HOST
#include <stdio.h>
#include <string.h>

static void tuic5_names(char *mapping, char *event, size_t capacity, unsigned long pid)
{
    if (mapping)
    {
        snprintf(mapping, capacity, "Local\\TranscenUiLayer5-%lu", pid);
    }
    if (event)
    {
        snprintf(event, capacity, "Local\\TranscenUiLayer5-%lu-frame", pid);
    }
}

static HANDLE tuic5_create(const char *mapping, Tuic5Header **header)
{
    HANDLE handle = CreateFileMappingA(INVALID_HANDLE_VALUE, NULL, PAGE_READWRITE, 0,
        TUIC5_MAPPING_BYTES, mapping);
    if (!handle)
    {
        return NULL;
    }
    void *view = MapViewOfFile(handle, FILE_MAP_ALL_ACCESS, 0, 0, TUIC5_MAPPING_BYTES);
    if (!view)
    {
        CloseHandle(handle);
        return NULL;
    }
    *header = (Tuic5Header *)view;
    return handle;
}

static int tuic5_write_frame(Tuic5Header *header, int visible, int width, int height,
                             int originX, int originY, const float *verts, int vertices,
                             const int *skin, int skinWidth, int skinHeight, int skinRevision,
                             int style)
{
    unsigned char *base = (unsigned char *)header;
    if (!header || header->magic != (LONG)TUIC5_MAGIC)
    {
        return 0;
    }
    if (skin && skinRevision != (int)header->skinRevision && skinWidth > 0 && skinHeight > 0 &&
        skinWidth <= TUIC5_MAX_SKIN_WIDTH && skinHeight <= TUIC5_MAX_SKIN_HEIGHT)
    {
        memcpy(base + TUIC5_SKIN_OFFSET, skin, (size_t)skinWidth * (size_t)skinHeight * 4);
        header->skinWidth = skinWidth;
        header->skinHeight = skinHeight;
        header->skinRevision = skinRevision;
    }
    if (vertices < 0)
    {
        vertices = 0;
    }
    if (vertices > TUIC5_MAX_VERTICES)
    {
        vertices = TUIC5_MAX_VERTICES;
    }
    InterlockedIncrement((LONG *)&header->sequence);
    header->visible = visible;
    header->width = width;
    header->height = height;
    header->originX = originX;
    header->originY = originY;
    header->vertexCount = vertices;
    header->style = style;
    if (verts && vertices)
    {
        memcpy(base + TUIC5_VERTEX_OFFSET, verts, (size_t)vertices * 6 * sizeof(float));
    }
    InterlockedIncrement((LONG *)&header->frame);
    InterlockedIncrement((LONG *)&header->sequence);
    return 1;
}
#endif

#endif
