package cn.callfans.mobile.server.config.api.linked;

import lombok.Data;
import lombok.Getter;
import lombok.experimental.Accessors;
import lombok.extern.slf4j.Slf4j;

/**
 * @描述：循环链表
 * @創建人： Harman/Kardon
 * @創建時間：2024年06月07日 10:06
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Slf4j
public abstract class CircularLinkedList<T> {

    /**
     * 头部
     */
    @Getter
    protected Node<T> head;
    /**
     * 尾部
     */
    @Getter
    protected Node<T> tail;

    protected int size;

    public boolean isEmpty() {
        return size == 0;
    }

    public void addHead(Node<T> node) {
        if (isEmpty()) {
            node.next = node;
            tail = head = node;
        } else {
            tail.next = node;
            node.next = head;
            head.prev = node;
            head = node;
        }
        size++;
    }

    public void addTail(Node<T> node) {
        if (isEmpty()) {
            node.next = node;
            tail = head = node;
        } else {
            tail.next = node;
            node.prev = tail;
            node.next = head;
            tail = node;
        }
        size++;
    }

    public void delNode(Node<T> node) {
        Node<T> current = head;
        Node<T> prev  = null;

        while (current != null) {
            if (current.equals(node)) {
                if (prev == null) {
                    head = current.next;
                } else {
                    prev.next = current.next;
                }
                current = null;
                return;
            }
            prev = current;
            current = current.next;
        }

    }


    @Data
    @Accessors(chain = true)
    public static class Node<T> {

        private T data;

        private Node<T> prev;

        private Node<T> next;

        public Node(T data) {
            this.data = data;
        }
    }
}
